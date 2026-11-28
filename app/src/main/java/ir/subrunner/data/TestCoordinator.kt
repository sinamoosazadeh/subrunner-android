package ir.subrunner.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import ir.subrunner.domain.FailCode
import ir.subrunner.domain.NetworkClass
import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeStatus
import ir.subrunner.tester.TesterClient
import ir.subrunner.tester.TesterEvent
import ir.subrunner.tester.TesterSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json

enum class TestMode { UNTESTED, RECHECK, TOP_UP }

data class TestSummary(
    val runId: Long,
    val queued: Int,
    val tested: Int,
    val passed: Int,
    val confirmed: Int,
    val failed: Int,
    val engineVersion: String,
    val networkClass: String,
    val cancelled: Boolean,
    val elapsedMs: Long,
)

sealed interface TestEvent {
    data class Started(val runId: Long, val queued: Int, val mode: TestMode) : TestEvent

    data class Progress(
        val tested: Int,
        val total: Int,
        val passed: Int,
        val confirmed: Int,
        val stage: Int,
    ) : TestEvent

    data class NodeResult(val nodeId: Long, val ok: Boolean, val latencyMs: Long?, val stage: Int) : TestEvent

    data class Finished(val summary: TestSummary) : TestEvent

    data class Failed(val reason: FailCode, val message: String) : TestEvent
}

/**
 * Test orchestration across the process boundary.
 *
 * Stage 0 happens during import (static validation). Stage 1 (TCP) and stage 2 (real engine probe)
 * run inside the `:tester` process. Stage 3 (confirmation with a bounded download) is requested for
 * the best candidates of the run. Only stage 2/3 results can mark a node PASSED.
 */
class TestCoordinator(
    private val context: Context,
    private val nodes: NodeRepository,
    private val settings: SettingsRepository,
    private val runs: RunRepository,
    private val tester: TesterClient,
    private val logs: LogRepository,
) {

    private val json = Json { ignoreUnknownKeys = true }

    fun run(mode: TestMode, requestedLimit: Int? = null): Flow<TestEvent> = flow {
        val config = settings.current()
        val networkClass = currentNetworkClass()
        if (networkClass == null) {
            emit(TestEvent.Failed(FailCode.NO_INTERNET, "no active network"))
            return@flow
        }
        val cap = (requestedLimit ?: config.perRunCap).coerceIn(1, 5000)
        val candidates: List<Pair<Long, Node>> = when (mode) {
            TestMode.UNTESTED -> nodes.untested(cap)
            TestMode.RECHECK -> recheckCandidates(cap, config)
            TestMode.TOP_UP -> nodes.bestPassed(cap, config.allowInsecureNodes)
        }
        if (candidates.isEmpty()) {
            emit(TestEvent.Failed(FailCode.UNKNOWN, "no candidates to test"))
            return@flow
        }
        // A node with `insecure` TLS is never tested unless the owner explicitly opts in.
        val eligible = candidates.filter { !it.second.insecure || config.allowInsecureNodes }
        val skipped = candidates.size - eligible.size
        val runId = runs.start(
            type = "TEST",
            params = json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.builtins.serializer<String>(),
                    kotlinx.serialization.builtins.serializer<String>(),
                ),
                mapOf(
                    "mode" to mode.name,
                    "queued" to eligible.size.toString(),
                    "skippedInsecure" to skipped.toString(),
                    "network" to networkClass.name,
                ),
            ),
        )
        emit(TestEvent.Started(runId, eligible.size, mode))

        val testerSettings = TesterSettings(
            stage1Concurrency = config.stage1Concurrency,
            stage2Concurrency = config.stage2Concurrency,
            sessionPoolSize = config.stage2Concurrency.coerceIn(1, 6),
            probeTimeoutMs = config.probeTimeoutMs,
            probeRetries = config.probeRetries,
            probeUrls = config.probeUrls.ifEmpty { AppSettings.DEFAULT_PROBES },
            confirmDownloadBytes = 256 * 1024,
        )

        val startedAt = System.currentTimeMillis()
        var tested = 0
        var passed = 0
        var confirmed = 0
        var engineVersion = "unknown"
        var cancelled = false
        val passedNodes = ArrayList<Pair<Long, Node>>()
        val latencies = HashMap<Long, Long>()

        val batches = eligible.chunked(BATCH)
        try {
            for ((index, batch) in batches.withIndex()) {
                val byIndex = batch.mapIndexed { i, pair -> i to pair }.toMap()
                tester.testBatch(batch.map { it.second }, stage = 2, settings = testerSettings).collect { event ->
                    when (event) {
                        is TesterEvent.Result -> {
                            val target = byIndex[event.nodeIndex] ?: return@collect
                            engineVersion = event.engineVersion
                            tested++
                            nodes.recordTest(
                                nodeId = target.first,
                                runId = runId,
                                stage = event.stage,
                                ok = event.ok,
                                failCode = event.failCode?.name,
                                ttfbMs = event.ttfbMs,
                                totalMs = event.totalMs,
                                kbps = event.kbps,
                                endpoint = event.endpoint,
                                engineVersion = event.engineVersion,
                                networkClass = networkClass.name,
                                ttlHours = config.passedTtlHours,
                            )
                            if (event.ok) {
                                passed++
                                passedNodes += target
                                latencies[target.first] = event.ttfbMs ?: Long.MAX_VALUE
                                emit(TestEvent.NodeResult(target.first, true, event.ttfbMs, event.stage))
                            } else {
                                emit(TestEvent.NodeResult(target.first, false, null, event.stage))
                            }
                            emit(
                                TestEvent.Progress(
                                    tested = tested,
                                    total = eligible.size,
                                    passed = passed,
                                    confirmed = confirmed,
                                    stage = 2,
                                ),
                            )
                        }
                        is TesterEvent.Error -> {
                            logs.append("WARN", "tester", "tester error: ${event.message}")
                            emit(TestEvent.Failed(FailCode.ENGINE_CRASH, event.message))
                        }
                        else -> Unit
                    }
                }
                logs.append(
                    "INFO",
                    "tester",
                    "batch ${index + 1}/${batches.size} done: tested=$tested passed=$passed",
                )
            }

            // Stage 3: confirm the best candidates with a bounded download.
            val confirmK = config.confirmK.coerceIn(1, 200)
            val toConfirm = passedNodes
                .sortedBy { latencies[it.first] ?: Long.MAX_VALUE }
                .take(confirmK)
            if (toConfirm.isNotEmpty()) {
                val confirmSettings = testerSettings.copy(confirmDownloadBytes = 256 * 1024)
                val byIndex = toConfirm.mapIndexed { i, pair -> i to pair }.toMap()
                tester.testBatch(toConfirm.map { it.second }, stage = 3, settings = confirmSettings).collect { event ->
                    if (event is TesterEvent.Result) {
                        val target = byIndex[event.nodeIndex] ?: return@collect
                        if (event.ok) confirmed++
                        nodes.recordTest(
                            nodeId = target.first,
                            runId = runId,
                            stage = 3,
                            ok = event.ok,
                            failCode = event.failCode?.name,
                            ttfbMs = event.ttfbMs,
                            totalMs = event.totalMs,
                            kbps = event.kbps,
                            endpoint = event.endpoint,
                            engineVersion = event.engineVersion,
                            networkClass = networkClass.name,
                            ttlHours = config.passedTtlHours,
                        )
                        emit(TestEvent.NodeResult(target.first, event.ok, event.ttfbMs, 3))
                        emit(
                            TestEvent.Progress(
                                tested = tested,
                                total = eligible.size,
                                passed = passed,
                                confirmed = confirmed,
                                stage = 3,
                            ),
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            cancelled = true
            runs.finish(runId, "CANCELLED", json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.builtins.serializer<String>(),
                    kotlinx.serialization.builtins.serializer<String>(),
                ),
                mapOf("tested" to tested.toString(), "passed" to passed.toString()),
            ))
            throw e
        }

        val summary = TestSummary(
            runId = runId,
            queued = eligible.size,
            tested = tested,
            passed = passed,
            confirmed = confirmed,
            failed = tested - passed,
            engineVersion = engineVersion,
            networkClass = networkClass.name,
            cancelled = cancelled,
            elapsedMs = System.currentTimeMillis() - startedAt,
        )
        runs.finish(
            runId,
            if (cancelled) "CANCELLED" else "DONE",
            json.encodeToString(
                kotlinx.serialization.builtins.MapSerializer(
                    kotlinx.serialization.builtins.serializer<String>(),
                    kotlinx.serialization.builtins.serializer<String>(),
                ),
                mapOf(
                    "tested" to tested.toString(),
                    "passed" to passed.toString(),
                    "confirmed" to confirmed.toString(),
                    "engine" to engineVersion,
                    "network" to networkClass.name,
                ),
            ),
        )
        logs.append("INFO", "tester", "run $runId finished: passed=$passed confirmed=$confirmed")
        emit(TestEvent.Finished(summary))
    }.flowOn(Dispatchers.IO)

    private suspend fun recheckCandidates(cap: Int, config: AppSettings): List<Pair<Long, Node>> {
        val stale = nodes.byState(NodeStatus.STALE, cap).mapNotNull { entity ->
            NodeCodec.decode(entity.specJson)?.let { entity.id to it }
        }
        if (stale.size >= cap) return stale.take(cap)
        val passed = nodes.bestPassed(cap - stale.size, config.allowInsecureNodes)
        return stale + passed
    }

    private fun currentNetworkClass(): NetworkClass? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return NetworkClass.OTHER
        val network = manager.activeNetwork ?: return null
        val capabilities = manager.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        return when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkClass.WIFI
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkClass.CELL
            else -> NetworkClass.OTHER
        }
    }

    companion object {
        private const val BATCH = 200
    }
}
