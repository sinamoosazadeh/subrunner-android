package ir.subrunner.tester

import android.content.Context
import android.util.Log
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SystemProxyStatus
import ir.subrunner.domain.FailCode
import ir.subrunner.domain.Node
import ir.subrunner.engine.BasePlatformInterface
import ir.subrunner.engine.LibboxBootstrap
import ir.subrunner.engine.ProxyEngine
import ir.subrunner.engine.ProbeInbound
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import kotlin.math.min

/** Settings snapshot handed to the tester process (no database access there). */
@Serializable
data class TesterSettings(
    val stage1Concurrency: Int = 250,
    val stage2Concurrency: Int = 32,
    val sessionPoolSize: Int = 4,
    val probeTimeoutMs: Int = 7000,
    val probeRetries: Int = 1,
    val probeUrls: List<String> = listOf("https://cp.cloudflare.com/generate_204"),
    val tcpPrecheckEnabled: Boolean = true,
    val tcpTimeoutMs: Int = 2500,
    val confirmDownloadBytes: Int = 256 * 1024,
)

sealed interface TesterEvent {
    data class Result(
        val nodeIndex: Int,
        val ok: Boolean,
        val stage: Int,
        val failCode: FailCode?,
        val ttfbMs: Long?,
        val totalMs: Long?,
        val endpoint: String?,
        val kbps: Int?,
        val engineVersion: String,
        val note: String = "",
    ) : TesterEvent

    data class Progress(val tested: Int, val total: Int, val passed: Int) : TesterEvent

    data class Done(val tested: Int, val passed: Int, val cancelled: Boolean) : TesterEvent

    data class Error(val message: String) : TesterEvent
}

/**
 * Runs real proxy probes inside the isolated :tester process.
 *
 * Isolation rules:
 *  * this process never creates a system VPN (openTun always fails),
 *  * the only listener is a loopback SOCKS5 inbound with per-session random credentials,
 *  * cancelling tears down the engine sessions of this process only.
 */
class TesterEngine(
    private val context: Context,
    private val engine: ProxyEngine,
    private val onEvent: (TesterEvent) -> Unit,
) : CommandServerHandler {

    /** TUN creation always throws here: the tester process must never raise a system VPN. */
    private val platform: BasePlatformInterface = object : BasePlatformInterface() {}

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val probeRunner = ProbeRunner()
    private val random = SecureRandom()

    private val _state = MutableStateFlow("idle")
    val state: StateFlow<String> = _state

    @Volatile
    private var cancelled = false

    fun startBatch(
        requestId: Int,
        nodes: List<Node>,
        stage: Int,
        settings: TesterSettings,
    ) {
        cancel()
        cancelled = false
        job = scope.launch {
            try {
                LibboxBootstrap.ensure(context, "tester")
                _state.value = "running"
                val sessions = ArrayList<Session>()
                val poolSize = min(maxOf(settings.sessionPoolSize, 1), maxOf(settings.stage2Concurrency, 1))
                try {
                    repeat(poolSize) { index ->
                        sessions += createSession(index)
                    }
                    runPool(requestId, nodes, stage, settings, sessions)
                } finally {
                    sessions.forEach { session -> runCatching { session.close() } }
                    _state.value = "idle"
                }
            } catch (e: CancellationException) {
                _state.value = "idle"
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "tester batch failed", e)
                _state.value = "idle"
                onEvent(TesterEvent.Error(e.javaClass.simpleName))
            }
        }
    }

    private suspend fun runPool(
        requestId: Int,
        nodes: List<Node>,
        stage: Int,
        settings: TesterSettings,
        sessions: List<Session>,
    ) {
        val pool = Channel<Session>(sessions.size)
        sessions.forEach { pool.trySend(it) }
        val total = nodes.size
        val tested = java.util.concurrent.atomic.AtomicInteger(0)
        val passed = java.util.concurrent.atomic.AtomicInteger(0)
        val progressStep = maxOf(total / 100, 1)

        coroutineScope {
            for ((index, node) in nodes.withIndex()) {
                launch {
                    if (cancelled) return@launch
                    val session = pool.receive()
                    try {
                        val outcome = withContext(Dispatchers.IO) { testNode(node, stage, settings, session) }
                        val done = tested.incrementAndGet()
                        if (outcome.ok) passed.incrementAndGet()
                        onEvent(outcome.copy(nodeIndex = index, stage = stage))
                        if (done % progressStep == 0 || done == total) {
                            onEvent(TesterEvent.Progress(done, total, passed.get()))
                        }
                    } finally {
                        pool.send(session)
                    }
                }
            }
        }
        onEvent(TesterEvent.Done(tested.get(), passed.get(), cancelled))
    }

    private fun testNode(node: Node, stage: Int, settings: TesterSettings, session: Session): TesterEvent.Result {
        val engineVersion = engine.version
        // Stage 1: cheap reachability filter. Never produces PASSED.
        if (settings.tcpPrecheckEnabled && !node.protocol.isQuic) {
            val precheck = tcpPrecheck(node, settings.tcpTimeoutMs)
            if (precheck != null) {
                return TesterEvent.Result(
                    nodeIndex = 0,
                    ok = false,
                    stage = 1,
                    failCode = precheck.first,
                    ttfbMs = null,
                    totalMs = precheck.second,
                    endpoint = null,
                    kbps = null,
                    engineVersion = engineVersion,
                    note = "tcp precheck",
                )
            }
        }

        val config = engine.buildProbeConfig(node, ProbeInbound(session.port, session.username, session.password))
        try {
            session.server.startOrReloadService(config, OverrideOptions())
        } catch (e: Exception) {
            return TesterEvent.Result(
                nodeIndex = 0,
                ok = false,
                stage = 2,
                failCode = FailCode.ENGINE_REJECTED_CONFIG,
                ttfbMs = null,
                totalMs = null,
                endpoint = null,
                kbps = null,
                engineVersion = engineVersion,
                note = firstLine(e),
            )
        }

        var lastResult: ProbeRunner.ProbeResult? = null
        val attempts = maxOf(settings.probeRetries, 0) + 1
        var endpointUsed = ""
        for (attempt in 0 until attempts) {
            if (cancelled) break
            val endpoints = rotate(settings.probeUrls, attempt)
            var success = false
            for (endpoint in endpoints) {
                endpointUsed = endpoint
                val result = probeRunner.probe(
                    port = session.port,
                    username = session.username,
                    password = session.password,
                    endpoint = endpoint,
                    timeoutMs = settings.probeTimeoutMs,
                )
                lastResult = result
                if (result.ok) {
                    success = true
                    break
                }
            }
            if (success) break
            if (attempt < attempts - 1) Thread.sleep(150L + random.nextInt(150))
        }

        val finalResult = lastResult
        if (finalResult == null || !finalResult.ok) {
            runCatching { session.server.closeService() }
            return TesterEvent.Result(
                nodeIndex = 0,
                ok = false,
                stage = 2,
                failCode = finalResult?.code ?: FailCode.TIMEOUT,
                ttfbMs = finalResult?.ttfbMs,
                totalMs = finalResult?.totalMs,
                endpoint = endpointUsed.takeIf { it.isNotEmpty() },
                kbps = null,
                engineVersion = engineVersion,
                note = finalResult?.detail ?: "no probe",
            )
        }

        // Stage 3: bounded download sample for confirmation.
        var kbps: Int? = null
        if (stage >= 3 && settings.confirmDownloadBytes > 0) {
            val download = probeRunner.probe(
                port = session.port,
                username = session.username,
                password = session.password,
                endpoint = CONFIRM_URL,
                timeoutMs = maxOf(settings.probeTimeoutMs, 8000),
                downloadLimitBytes = settings.confirmDownloadBytes,
            )
            if (download.ok && download.totalMs > 0) {
                kbps = ((download.bodyBytes.toLong() * 8) / download.totalMs).toInt()
            }
        }
        runCatching { session.server.closeService() }
        return TesterEvent.Result(
            nodeIndex = 0,
            ok = true,
            stage = stage,
            failCode = null,
            ttfbMs = finalResult.ttfbMs,
            totalMs = finalResult.totalMs,
            endpoint = finalResult.endpoint,
            kbps = kbps,
            engineVersion = engineVersion,
        )
    }

    private fun tcpPrecheck(node: Node, timeoutMs: Int): Pair<FailCode, Long>? {
        val started = System.currentTimeMillis()
        val address = try {
            java.net.InetAddress.getByName(node.host)
        } catch (e: Exception) {
            return FailCode.DNS_FAIL to (System.currentTimeMillis() - started)
        }
        val elapsed = System.currentTimeMillis() - started
        Socket().use { socket ->
            return try {
                socket.connect(InetSocketAddress(address, node.port), timeoutMs)
                null
            } catch (e: java.net.SocketTimeoutException) {
                FailCode.TCP_TIMEOUT to (System.currentTimeMillis() - started)
            } catch (e: Exception) {
                if (elapsed > timeoutMs) FailCode.TCP_TIMEOUT to (System.currentTimeMillis() - started)
                else FailCode.TCP_TIMEOUT to (System.currentTimeMillis() - started)
            }
        }
    }

    private fun rotate(list: List<String>, attempt: Int): List<String> {
        if (list.isEmpty()) return listOf(DEFAULT_PROBE)
        if (attempt == 0) return list
        val shift = attempt % list.size
        return list.drop(shift) + list.take(shift)
    }

    private fun firstLine(e: Exception): String =
        (e.message ?: e.javaClass.simpleName).lineSequence().firstOrNull { it.isNotBlank() }?.take(160) ?: "engine error"

    private fun createSession(index: Int): Session {
        val port = allocatePort()
        val username = "sr" + randomHex(6)
        val password = randomHex(12)
        val server = CommandServer(this, platform)
        server.start()
        Log.i(TAG, "session $index listening on 127.0.0.1:$port")
        return Session(server, port, username, password)
    }

    private fun allocatePort(): Int {
        repeat(24) {
            val port = 30000 + random.nextInt(25000)
            try {
                java.net.ServerSocket().use { socket ->
                    socket.reuseAddress = false
                    socket.bind(InetSocketAddress("127.0.0.1", port))
                }
                return port
            } catch (e: Exception) {
                // try another port
            }
        }
        throw IllegalStateException("no free loopback port")
    }

    private fun randomHex(length: Int): String {
        val bytes = ByteArray(length)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun cancel() {
        cancelled = true
        job?.cancel()
        job = null
    }

    fun close() {
        cancel()
        scope.cancel()
    }

    private class Session(
        val server: CommandServer,
        val port: Int,
        val username: String,
        val password: String,
    ) {
        fun close() {
            runCatching { server.closeService() }
            runCatching { server.close() }
        }
    }

    // --- CommandServerHandler ---

    override fun serviceStop() {
        // Engines here are per-probe; nothing else to stop.
    }

    override fun serviceReload() {
        // Reload is driven explicitly by the tester loop.
    }

    override fun getSystemProxyStatus(): SystemProxyStatus? = SystemProxyStatus()

    override fun setSystemProxyEnabled(enabled: Boolean) {
        // The tester process never manipulates system proxy settings.
    }

    override fun triggerNativeCrash() {
        throw IllegalStateException("subrunner: crash trigger disabled")
    }

    override fun writeDebugMessage(message: String?) {
        Log.d(TAG, "engine: $message")
    }

    override fun connectSSHAgent(): Int {
        throw IllegalStateException("subrunner: ssh agent unavailable in tester")
    }

    companion object {
        private const val TAG = "SubRunnerTester"
        private const val DEFAULT_PROBE = "https://cp.cloudflare.com/generate_204"
        private const val CONFIRM_URL = "https://speed.cloudflare.com/__down?bytes=262144"
    }
}
