package ir.subrunner.data

import ir.subrunner.database.AppDatabase
import ir.subrunner.database.LogEntity
import ir.subrunner.database.NodeEntity
import ir.subrunner.database.NodeStateEntity
import ir.subrunner.database.RunEntity
import ir.subrunner.database.SourceEntity
import ir.subrunner.database.TestResultEntity
import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeStatus
import ir.subrunner.security.Redactor

/** Node catalog access used by every screen and by the tester orchestration. */
class NodeRepository(private val database: AppDatabase) {

    suspend fun passedPage(
        includeInsecure: Boolean,
        protocol: String,
        search: String,
        networkClass: String,
        confirmedOnly: Boolean,
        afterLatency: Long,
        afterId: Long,
        limit: Int,
    ) = database.nodeDao().passedPage(
        includeInsecure = if (includeInsecure) 1 else 0,
        protocol = protocol,
        search = search,
        networkClass = networkClass,
        confirmedOnly = if (confirmedOnly) 1 else 0,
        afterLatency = afterLatency,
        afterId = afterId,
        limit = limit,
    )

    fun observePassedCount() = database.nodeDao().observePassedCount()

    fun observeStatusCounts() = database.nodeDao().observeStatusCounts()

    fun observeFailures() = database.nodeDao().observeFailures()

    fun observeRecentResults(limit: Int = 100) = database.nodeDao().observeRecentResults(limit)

    /** Candidates for a test run: nodes that were never tested, newest first. */
    suspend fun untested(limit: Int): List<Pair<Long, Node>> =
        database.nodeDao().untested(limit).mapNotNull { entity ->
            NodeCodec.decode(entity.specJson)?.let { entity.id to it }
        }

    /** Best PASSED nodes inside their TTL, ordered by latency. */
    suspend fun bestPassed(limit: Int, includeInsecure: Boolean, ttlMs: Long = 0): List<Pair<Long, Node>> {
        val now = System.currentTimeMillis()
        return database.nodeDao().bestPassed(now, if (includeInsecure) 1 else 0, limit).mapNotNull { entity ->
            NodeCodec.decode(entity.specJson)?.let { entity.id to it }
        }
    }

    suspend fun byId(id: Long): NodeEntity? = database.nodeDao().byId(id)

    suspend fun state(nodeId: Long): NodeStateEntity? = database.nodeDao().state(nodeId)

    suspend fun statusCounts(): Map<String, Long> =
        database.nodeDao().statusCounts().associate { it.status to it.total }

    suspend fun total(): Long = database.nodeDao().count()

    suspend fun insecureCount(): Long = database.nodeDao().insecureCount()

    suspend fun search(query: String, limit: Int = 100): List<NodeEntity> =
        database.nodeDao().search("%$query%", limit)

    suspend fun byState(status: NodeStatus, limit: Int = 100): List<NodeEntity> =
        database.nodeDao().byState(status.name, limit)

    suspend fun allNodes(): List<NodeEntity> = database.nodeDao().allNodes()

    suspend fun setPinned(nodeId: Long, pinned: Boolean) = database.nodeDao().setPinned(nodeId, pinned)

    suspend fun deleteUnpinned(nodeId: Long) = database.nodeDao().deleteUnpinned(nodeId)

    suspend fun expirePassed(): Int =
        database.nodeDao().expirePassed(System.currentTimeMillis(), NodeStatus.STALE.name)

    suspend fun resultsForRun(runId: Long): List<TestResultEntity> = database.nodeDao().resultsByRun(runId)

    /**
     * Persists one probe result and updates the node state with pass/fail streaks, best known
     * latency, confirmation flag and TTL.
     */
    suspend fun recordTest(
        nodeId: Long,
        runId: Long?,
        stage: Int,
        ok: Boolean,
        failCode: String?,
        ttfbMs: Long?,
        totalMs: Long?,
        kbps: Int?,
        endpoint: String?,
        engineVersion: String,
        networkClass: String,
        ttlHours: Int,
    ) {
        val now = System.currentTimeMillis()
        val dao = database.nodeDao()
        dao.insertTestResult(
            TestResultEntity(
                nodeId = nodeId,
                runId = runId,
                at = now,
                networkClass = networkClass,
                stage = stage,
                ok = ok,
                failCode = if (ok) null else (failCode ?: "UNKNOWN"),
                tcpMs = null,
                handshakeMs = null,
                ttfbMs = ttfbMs,
                kbps = kbps,
                engineVersion = engineVersion,
                endpoint = endpoint,
            ),
        )
        val previous = dao.state(nodeId) ?: NodeStateEntity(nodeId = nodeId, status = NodeStatus.NEW.name)
        val ttlMs = ttlHours.coerceIn(1, 24 * 30).toLong() * 60L * 60L * 1000L
        val updated = if (ok) {
            previous.copy(
                status = NodeStatus.PASSED.name,
                passStreak = previous.passStreak + 1,
                failStreak = 0,
                lastPassAt = now,
                lastTestAt = now,
                nextEligibleAt = now + ttlMs,
                bestLatencyMs = minOf(previous.bestLatencyMs ?: Long.MAX_VALUE, ttfbMs ?: (totalMs ?: 0L))
                    .takeIf { it > 0 && it != Long.MAX_VALUE },
                bestThroughputKbps = maxOf(previous.bestThroughputKbps ?: 0, kbps ?: 0).takeIf { it > 0 },
                confirmed = stage >= 3,
                networkClass = networkClass,
                lastFailCode = null,
                ttlExpiresAt = now + ttlMs,
            )
        } else {
            previous.copy(
                status = NodeStatus.FAILED.name,
                passStreak = 0,
                failStreak = previous.failStreak + 1,
                lastTestAt = now,
                nextEligibleAt = now + FAIL_BACKOFF_MS,
                networkClass = networkClass,
                lastFailCode = failCode ?: "UNKNOWN",
            )
        }
        dao.updateState(updated)
        dao.trimResults(nodeId, MAX_RESULTS_PER_NODE)
    }

    suspend fun setStatus(nodeId: Long, status: NodeStatus) =
        database.nodeDao().setStatus(nodeId, status.name)

    companion object {
        private const val MAX_RESULTS_PER_NODE = 10
        private const val FAIL_BACKOFF_MS = 30L * 60L * 1000L
    }
}

/** Source catalog operations. */
class SourceRepository(private val database: AppDatabase) {

    fun observe() = database.sourceDao().observeAll()

    suspend fun all(): List<SourceEntity> = database.sourceDao().all()

    suspend fun enabled(): List<SourceEntity> = database.sourceDao().enabled()

    suspend fun ensureSeeded(catalog: CatalogFile, region: String) {
        if (database.sourceDao().count() > 0) return
        database.sourceDao().insertAll(Catalog.toEntities(catalog, region, System.currentTimeMillis()))
    }

    suspend fun addCustom(canonicalUrl: String, name: String): Long {
        database.sourceDao().byCanonicalUrl(canonicalUrl)?.let { return it.id }
        return database.sourceDao().insert(
            SourceEntity(
                url = canonicalUrl,
                canonicalUrl = canonicalUrl,
                kind = "AUTO",
                tier = "CUSTOM",
                region = "GLOBAL",
                family = "custom",
                enabled = true,
                userAdded = true,
                displayName = name,
                lastStatus = "NEW",
            ),
        )
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) = database.sourceDao().setEnabled(id, enabled)

    suspend fun delete(id: Long) = database.sourceDao().deleteUserSource(id)

    suspend fun applyRegion(region: String) {
        database.sourceDao().disableRegional()
        if (region != "GLOBAL") database.sourceDao().enableRegion(region)
    }

    suspend fun enabledCount(): Int = database.sourceDao().enabledCount()

    suspend fun recordQuarantine(id: Long, score: Double, quarantined: Boolean, reason: String?) =
        database.sourceDao().recordScore(id, score, quarantined, reason)
}

/** Run history. */
class RunRepository(private val database: AppDatabase) {
    fun observeRecent(limit: Int = 30) = database.runDao().observeRecent(limit)

    suspend fun start(type: String, params: String): Long =
        database.runDao().insert(
            RunEntity(type = type, startedAt = System.currentTimeMillis(), params = params, state = "RUNNING"),
        )

    suspend fun finish(id: Long, state: String, counters: String) =
        database.runDao().finish(id, state, System.currentTimeMillis(), counters)

    suspend fun byId(id: Long): RunEntity? = database.runDao().byId(id)

    /** A run that is still RUNNING after a process death can never finish. */
    suspend fun repairInterrupted(): Int =
        database.runDao().abandonRunning(System.currentTimeMillis())
}

/** Bounded, redacted log persistence. */
class LogRepository(private val database: AppDatabase, private val redactor: Redactor) {

    suspend fun append(level: String, tag: String, message: String) {
        val redacted = redactor.redact(message).take(MAX_MESSAGE)
        database.logDao().insert(
            LogEntity(at = System.currentTimeMillis(), level = level, tag = tag.take(40), message = redacted),
        )
        database.logDao().trim(MAX_ROWS)
    }

    fun observe(limit: Int = 500) = database.logDao().observeRecent(limit)

    suspend fun search(query: String, limit: Int = 200) = database.logDao().search(query, limit)

    suspend fun clear() = database.logDao().clear()

    companion object {
        private const val MAX_ROWS = 2000
        private const val MAX_MESSAGE = 2000
    }
}
