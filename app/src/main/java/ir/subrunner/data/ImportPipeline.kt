package ir.subrunner.data

import android.content.Context
import androidx.room.withTransaction
import ir.subrunner.database.AppDatabase
import ir.subrunner.database.NodeEntity
import ir.subrunner.database.NodeStateEntity
import ir.subrunner.database.RunEntity
import ir.subrunner.database.SourceEntity
import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeStatus
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.network.HttpFetcher
import ir.subrunner.network.UrlPolicy
import ir.subrunner.parser.Base64Codec
import ir.subrunner.parser.ClashYamlParser
import ir.subrunner.parser.ContentSniffer
import ir.subrunner.parser.FeedFormat
import ir.subrunner.parser.MetaMarkdownParser
import ir.subrunner.parser.NodeSanity
import ir.subrunner.parser.NodeUriParser
import ir.subrunner.parser.SingBoxJsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicLong

/** Per-source ingestion statistics, shown in the Import Summary screen. */
data class SourceStat(
    val sourceId: Long = 0,
    val name: String = "",
    val kind: String = "",
    val region: String = "GLOBAL",
    val status: String = "PENDING",
    val reason: String? = null,
    val bytes: Long = 0,
    val changed: Boolean = false,
    val candidates: Long = 0,
    val parsed: Long = 0,
    val duplicates: Long = 0,
    val unsupported: Long = 0,
    val blocked: Long = 0,
    val rejected: Long = 0,
    val insecure: Long = 0,
    val format: String = "",
    val elapsedMs: Long = 0,
    val notes: String = "",
)

data class ImportCounters(
    val runId: Long = 0,
    val sourcesTotal: Int = 0,
    val sourcesDone: Int = 0,
    val sourcesFailed: Int = 0,
    val sourcesSkipped: Int = 0,
    val rawCandidates: Long = 0,
    val uniqueNodes: Long = 0,
    val supported: Long = 0,
    val unsupported: Long = 0,
    val blocked: Long = 0,
    val duplicates: Long = 0,
    val insecureAccepted: Long = 0,
    val bytes: Long = 0,
    val reasonCounts: Map<String, Long> = emptyMap(),
    val perSource: List<SourceStat> = emptyList(),
    val elapsedMs: Long = 0,
    val cancelled: Boolean = false,
)

sealed interface ImportEvent {
    data class Started(val runId: Long, val total: Int) : ImportEvent

    data class SourceStarted(val index: Int, val total: Int, val name: String) : ImportEvent

    data class Progress(val counters: ImportCounters, val etaSeconds: Long?) : ImportEvent

    data class SourceFinished(val stat: SourceStat) : ImportEvent

    data class Finished(val counters: ImportCounters) : ImportEvent

    data class Fatal(val reason: ReasonCode, val detail: String) : ImportEvent
}

/**
 * Streaming ingestion pipeline:
 * fetch -> sniff -> decode -> split -> parse -> validate -> canonicalize -> fingerprint ->
 * batched database upsert -> throttled progress Flow.
 *
 * Memory profile: candidates are consumed as a [Sequence]; only 32-byte fingerprints of the
 * current run are retained for in-batch de-duplication, so a 100k-line feed never materialises as
 * a list of Nodes.
 */
class ImportPipeline(
    private val context: Context,
    private val database: AppDatabase,
    private val fetcher: HttpFetcher,
    private val settingsRepository: SettingsRepository,
) {

    private val json = Json { encodeDefaults = true }

    fun run(sourceIds: List<Long>? = null, followMeta: Boolean = true): Flow<ImportEvent> = flow {
        val settings = settingsRepository.current()
        val allSources = database.sourceDao().all()
        val selected = when {
            sourceIds.isNullOrEmpty() -> allSources.filter { it.enabled && !it.quarantined }
            else -> allSources.filter { it.id in sourceIds }
        }
        val startedAt = System.currentTimeMillis()
        val runId = database.runDao().insert(
            RunEntity(
                type = "IMPORT",
                startedAt = startedAt,
                params = json.encodeToString(
                    kotlinx.serialization.builtins.MapSerializer(
                        kotlinx.serialization.builtins.serializer<String>(),
                        kotlinx.serialization.builtins.serializer<String>(),
                    ),
                    mapOf("sources" to (sourceIds?.joinToString(",") ?: "all"), "region" to settings.region),
                ),
                state = "RUNNING",
            ),
        )
        emit(ImportEvent.Started(runId, selected.size))
        if (selected.isEmpty()) {
            val empty = ImportCounters(runId = runId, elapsedMs = 0)
            database.runDao().finish(runId, "DONE", System.currentTimeMillis(), "{}")
            emit(ImportEvent.Finished(empty))
            return@flow
        }

        val fingerprints = HashSet<String>(4096)
        val reasons = HashMap<String, Long>()
        val stats = ArrayList<SourceStat>(selected.size)
        val counters = AtomicLong()

        var unique = 0L
        var supported = 0L
        var unsupported = 0L
        var blocked = 0L
        var duplicates = 0L
        var insecure = 0L
        var bytesTotal = 0L
        var candidatesTotal = 0L
        var sourceIndex = 0
        var lastEmit = 0L
        var cancelled = false

        val pending = ArrayList<Pair<Node, Long?>>(BATCH_SIZE)

        suspend fun flush() {
            if (pending.isEmpty()) return
            val batch = ArrayList(pending)
            pending.clear()
            database.withTransaction {
                for ((node, sourceId) in batch) {
                    upsert(node, sourceId, System.currentTimeMillis())
                }
            }
        }
        suspend fun bumpProgress(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastEmit < PROGRESS_INTERVAL_MS) return
            lastEmit = now
            val elapsed = now - startedAt
            val done = stats.size
            val rate = if (elapsed > 0) unique * 1000 / elapsed else 0
            val remaining = if (rate > 0) ((selected.size - done) * 1500L) / 1000 else null
            emit(
                ImportEvent.Progress(
                    ImportCounters(
                        runId = runId,
                        sourcesTotal = selected.size,
                        sourcesDone = stats.size,
                        sourcesFailed = stats.count { it.status == "FAILED" },
                        rawCandidates = candidatesTotal,
                        uniqueNodes = unique,
                        supported = supported,
                        unsupported = unsupported,
                        blocked = blocked,
                        duplicates = duplicates,
                        insecureAccepted = insecure,
                        bytes = bytesTotal,
                        reasonCounts = HashMap(reasons),
                        perSource = ArrayList(stats),
                        elapsedMs = elapsed,
                        cancelled = cancelled,
                    ),
                    etaSeconds = remaining,
                ),
            )
        }

        try {
            for (source in selected) {
                currentCoroutineContext().ensureActive()
                sourceIndex++
                emit(ImportEvent.SourceStarted(sourceIndex, selected.size, source.displayName))
                val sourceStart = System.currentTimeMillis()
                var stat = SourceStat(
                    sourceId = source.id,
                    name = source.displayName,
                    kind = source.kind,
                    region = source.region,
                    status = "RUNNING",
                )

                val result = fetcher.fetch(
                    source.url,
                    etag = source.etag,
                    lastModified = source.lastModified,
                    consentHosts = settings.consentHosts,
                )
                if (!result.ok) {
                    val mirror = source.mirrorUrl
                    val retried = if (mirror != null && result.error != ReasonCode.SOURCE_HTTP_FORBIDDEN) {
                        fetcher.fetch(mirror, consentHosts = settings.consentHosts)
                    } else {
                        null
                    }
                    val effective = if (retried?.ok == true) retried else result
                    if (!effective.ok) {
                        stat = stat.copy(
                            status = "FAILED",
                            reason = (effective.error ?: ReasonCode.SOURCE_FETCH_FAILED).name,
                            notes = effective.detail,
                            elapsedMs = System.currentTimeMillis() - sourceStart,
                        )
                        stats += stat
                        emit(ImportEvent.SourceFinished(stat))
                        database.sourceDao().recordFetch(
                            source.id,
                            System.currentTimeMillis(),
                            stat.status,
                            source.etag,
                            source.lastModified,
                            source.consecutiveFailures + 1,
                        )
                        bumpProgress(force = true)
                        continue
                    }
                    ingestSource(
                        source = source,
                        payload = effective.bytes ?: ByteArray(0),
                        contentType = effective.contentType,
                        etag = effective.etag,
                        lastModified = effective.lastModified,
                        notModified = false,
                        settings = settings,
                        pending = pending,
                        fingerprints = fingerprints,
                        reasons = reasons,
                        onFlush = { flush() },
                        onStat = { stat = it },
                        onCounters = { parsed, isUnique, dup, unsupp, blk, ins, cand ->
                            supported += parsed
                            unique += isUnique
                            duplicates += dup
                            unsupported += unsupp
                            blocked += blk
                            insecure += ins
                            bytesTotal += (effective.bytes?.size ?: 0).toLong()
                            candidatesTotal += cand
                            counters.addAndGet(cand)
                            flush()
                            bumpProgress()
                        },
                    )
                    stat = stat.copy(elapsedMs = System.currentTimeMillis() - sourceStart)
                    stats += stat
                    emit(ImportEvent.SourceFinished(stat))
                    database.sourceDao().recordFetch(
                        source.id,
                        System.currentTimeMillis(),
                        stat.status,
                        effective.etag ?: source.etag,
                        effective.lastModified ?: source.lastModified,
                        0,
                    )
                    database.sourceDao().recordYield(
                        source.id,
                        passed = source.passedTotal,
                        imported = source.importedTotal + stat.candidates,
                        supported = source.importedSupported + stat.parsed,
                    )
                    bumpProgress(force = true)
                    continue
                }

                if (result.notModified) {
                    stat = stat.copy(
                        status = "UNCHANGED",
                        elapsedMs = System.currentTimeMillis() - sourceStart,
                    )
                    stats += stat
                    emit(ImportEvent.SourceFinished(stat))
                    database.sourceDao().recordFetch(
                        source.id,
                        System.currentTimeMillis(),
                        stat.status,
                        source.etag,
                        source.lastModified,
                        0,
                    )
                    bumpProgress(force = true)
                    continue
                }

                // Meta-sources only contribute more Sources, never Nodes directly.
                val format = ContentSniffer.sniff(result.bytes ?: ByteArray(0), result.contentType)
                if (format == FeedFormat.META_MARKDOWN && followMeta) {
                    val markdown = (result.bytes ?: ByteArray(0)).toString(Charsets.UTF_8)
                    val extracted = MetaMarkdownParser.extract(markdown)
                    var added = 0
                    for (url in extracted.urls) {
                        val decision = UrlPolicy.decide(url, settings.consentHosts)
                        if (!decision.allowed) continue
                        val resolvedKind = "URI_LIST"
                        val exists = database.sourceDao().byCanonicalUrl(decision.canonicalUrl)
                        if (exists != null) continue
                        database.sourceDao().insert(
                            SourceEntity(
                                url = decision.canonicalUrl,
                                canonicalUrl = decision.canonicalUrl,
                                kind = resolvedKind,
                                tier = "META_DISCOVERED",
                                region = "GLOBAL",
                                family = decision.host,
                                enabled = true,
                                userAdded = false,
                                displayName = "${decision.host} feed",
                                lastStatus = "NEW",
                            ),
                        )
                        added++
                    }
                    stat = stat.copy(
                        status = "META",
                        reason = null,
                        notes = "discovered=$added ignored=${extracted.ignoredOutsideBlocks}",
                        candidates = extracted.urls.size.toLong(),
                        elapsedMs = System.currentTimeMillis() - sourceStart,
                    )
                    stats += stat
                    emit(ImportEvent.SourceFinished(stat))
                    database.sourceDao().recordFetch(
                        source.id,
                        System.currentTimeMillis(),
                        stat.status,
                        result.etag,
                        result.lastModified,
                        0,
                    )
                    bumpProgress(force = true)
                    continue
                }

                ingestSource(
                    source = source,
                    payload = result.bytes ?: ByteArray(0),
                    contentType = result.contentType,
                    etag = result.etag,
                    lastModified = result.lastModified,
                    notModified = false,
                    settings = settings,
                    pending = pending,
                    fingerprints = fingerprints,
                    reasons = reasons,
                    onFlush = { flush() },
                    onStat = { stat = it },
                    onCounters = { parsed, isUnique, dup, unsupp, blk, ins, cand ->
                        supported += parsed
                        unique += isUnique
                        duplicates += dup
                        unsupported += unsupp
                        blocked += blk
                        insecure += ins
                        bytesTotal += (result.bytes?.size ?: 0).toLong()
                        candidatesTotal += cand
                        counters.addAndGet(cand)
                        flush()
                        bumpProgress()
                    },
                )
                stat = stat.copy(elapsedMs = System.currentTimeMillis() - sourceStart)
                stats += stat
                emit(ImportEvent.SourceFinished(stat))
                database.sourceDao().recordFetch(
                    source.id,
                    System.currentTimeMillis(),
                    stat.status,
                    result.etag,
                    result.lastModified,
                    0,
                )
                val hash = result.contentHash
                if (hash != null && hash != source.contentHash) {
                    database.sourceDao().recordChange(source.id, hash, System.currentTimeMillis())
                }
                bumpProgress(force = true)
            }
            flush()
        } catch (e: CancellationException) {
            cancelled = true
            runCatching { flush() }
            throw e
        } catch (e: Exception) {
            runCatching { flush() }
            emit(ImportEvent.Fatal(ReasonCode.SOURCE_FETCH_FAILED, e.javaClass.simpleName))
        }

        val finalCounters = ImportCounters(
            runId = runId,
            sourcesTotal = selected.size,
            sourcesDone = stats.size,
            sourcesFailed = stats.count { it.status == "FAILED" },
            sourcesSkipped = stats.count { it.status == "UNCHANGED" },
            rawCandidates = candidatesTotal,
            uniqueNodes = unique,
            supported = supported,
            unsupported = unsupported,
            blocked = blocked,
            duplicates = duplicates,
            insecureAccepted = insecure,
            bytes = bytesTotal,
            reasonCounts = HashMap(reasons),
            perSource = stats,
            elapsedMs = System.currentTimeMillis() - startedAt,
            cancelled = cancelled,
        )
        database.runDao().finish(
            runId,
            if (cancelled) "CANCELLED" else "DONE",
            System.currentTimeMillis(),
            json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.builtins.serializer<String>(),
                    kotlinx.serialization.builtins.serializer<String>(),
                ),
                mapOf(
                    "candidates" to candidatesTotal.toString(),
                    "unique" to unique.toString(),
                    "supported" to supported.toString(),
                    "unsupported" to unsupported.toString(),
                    "blocked" to blocked.toString(),
                ),
            ),
        )
        emit(ImportEvent.Finished(finalCounters))
    }.flowOn(Dispatchers.IO)

    private suspend fun ingestSource(
        source: SourceEntity,
        payload: ByteArray,
        contentType: String?,
        etag: String?,
        lastModified: String?,
        notModified: Boolean,
        settings: AppSettings,
        pending: MutableList<Pair<Node, Long?>>,
        fingerprints: HashSet<String>,
        reasons: HashMap<String, Long>,
        onFlush: suspend () -> Unit,
        onStat: (SourceStat) -> Unit,
        onCounters: suspend (parsed: Long, unique: Long, duplicates: Long, unsupported: Long, blocked: Long, insecure: Long, candidates: Long) -> Unit,
    ) {
        val format = ContentSniffer.sniff(payload, contentType)
        var stat = SourceStat(
            sourceId = source.id,
            name = source.displayName,
            kind = source.kind,
            region = source.region,
            status = "RUNNING",
            bytes = payload.size.toLong(),
            changed = !notModified,
            format = format.name,
        )
        if (payload.size > settings.maxImportBytes) {
            onStat(stat.copy(status = "FAILED", reason = ReasonCode.SOURCE_TOO_LARGE.name))
            return
        }
        if (format == FeedFormat.HTML) {
            onStat(stat.copy(status = "FAILED", reason = ReasonCode.SOURCE_UNSUPPORTED_CONTENT.name, notes = "html"))
            return
        }

        var candidates = 0L
        var parsed = 0L
        var dup = 0L
        var unsupported = 0L
        var blocked = 0L
        var insecure = 0L
        var added = 0L
        val maxCandidates = settings.maxCandidatesPerSource

        suspend fun record(outcome: ParseOutcome) {
            when (outcome) {
                is ParseOutcome.Accepted -> {
                    val node = outcome.node
                    parsed++
                    if (node.insecure) insecure++
                    if (node.fingerprint in fingerprints) {
                        dup++
                    } else {
                        fingerprints += node.fingerprint
                        pending += node to source.id
                        added++
                        if (pending.size >= BATCH_SIZE) onFlush()
                    }
                }
                is ParseOutcome.Rejected -> {
                    val name = outcome.reason.name
                    reasons[name] = (reasons[name] ?: 0) + 1
                    if (name.startsWith("BLOCKED_HOST")) blocked++ else unsupported++
                }
            }
        }

        when (format) {
            FeedFormat.CLASH_YAML -> {
                val text = payload.toString(Charsets.UTF_8)
                val result = ClashYamlParser.parse(text, maxCandidates)
                candidates = result.nodes.size.toLong()
                for (outcome in result.nodes) {
                    if (candidates > maxCandidates) break
                    record(outcome)
                }
            }
            FeedFormat.SINGBOX_JSON -> {
                val text = payload.toString(Charsets.UTF_8)
                if (SingBoxJsonParser.isXrayDocument(text)) {
                    onStat(stat.copy(status = "SKIPPED", reason = ReasonCode.UNSUPPORTED_FORMAT.name, notes = "xray json"))
                    return
                }
                val result = SingBoxJsonParser.parse(text, maxCandidates)
                candidates = result.nodes.size.toLong()
                for (outcome in result.nodes) record(outcome)
            }
            FeedFormat.XRAY_JSON -> {
                onStat(stat.copy(status = "SKIPPED", reason = ReasonCode.UNSUPPORTED_FORMAT.name, notes = "xray json"))
                return
            }
            FeedFormat.META_MARKDOWN -> {
                onStat(stat.copy(status = "SKIPPED", reason = ReasonCode.SOURCE_EMPTY.name, notes = "meta only"))
                return
            }
            FeedFormat.URI_LIST, FeedFormat.B64_LIST, FeedFormat.UNKNOWN -> {
                val text = when (format) {
                    FeedFormat.B64_LIST -> Base64Codec.decodeNested(
                        payload.toString(Charsets.UTF_8).trim(),
                        settings.maxImportBytes,
                    ) ?: ""
                    else -> payload.toString(Charsets.UTF_8)
                }
                if (text.isEmpty()) {
                    onStat(stat.copy(status = "FAILED", reason = ReasonCode.SOURCE_EMPTY.name))
                    return
                }
                for (line in text.lineSequence()) {
                    if (candidates >= maxCandidates) break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    if (trimmed.startsWith("#") || trimmed.startsWith("//") || trimmed.startsWith(";")) continue
                    if (trimmed.length > MAX_LINE_LENGTH) {
                        reasons[ReasonCode.INVALID_URI.name] = (reasons[ReasonCode.INVALID_URI.name] ?: 0) + 1
                        continue
                    }
                    if (!trimmed.contains("://")) continue
                    candidates++
                    val outcome = NodeUriParser.parse(trimmed, settings.optInProtocols)
                    record(outcome)
                }
                if (format == FeedFormat.UNKNOWN && candidates == 0L) {
                    onStat(stat.copy(status = "FAILED", reason = ReasonCode.SOURCE_UNSUPPORTED_CONTENT.name))
                    return
                }
            }
            FeedFormat.HTML -> Unit
        }

        onFlush()
        onCounters(parsed, added, dup, unsupported, blocked, insecure, candidates)
        onStat(
            stat.copy(
                status = "OK",
                candidates = candidates,
                parsed = parsed,
                duplicates = dup,
                unsupported = unsupported,
                blocked = blocked,
                insecure = insecure,
                rejected = 0,
            ),
        )
    }

    private suspend fun upsert(node: Node, sourceId: Long?, now: Long) {
        val entity = NodeEntity(
            fingerprint = node.fingerprint,
            protocol = node.protocol.name,
            host = node.host,
            port = node.port,
            rawUri = node.rawUri,
            specJson = NodeCodec.encode(node),
            displayName = node.displayName,
            firstSeenAt = now,
            lastSeenAt = now,
            insecure = node.insecure,
        )
        val state = NodeStateEntity(
            nodeId = 0,
            status = NodeStatus.NEW.name,
            nextEligibleAt = 0,
        )
        database.importDao().upsertNode(entity, sourceId, now, state)
    }

    companion object {
        private const val BATCH_SIZE = 500
        private const val MAX_LINE_LENGTH = 8 * 1024
        private const val PROGRESS_INTERVAL_MS = 250L
    }
}
