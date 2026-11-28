package ir.subrunner.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import ir.subrunner.domain.Node
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * UI-process handle for the `:vpn` process.
 *
 * The controller never touches traffic: it starts the foreground service, forwards one command and
 * mirrors the state the service publishes. If the connection dies, the state flow reports it.
 */
class VpnController(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(VpnState())
    val state: StateFlow<VpnState> = _state.asStateFlow()

    private var bound = false
    private var messenger: Messenger? = null
    private var pendingBind: CompletableDeferred<Messenger>? = null

    private val replyHandler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == VpnProtocol.MSG_STATE) {
                val raw = msg.data?.getString(VpnProtocol.KEY_STATE_JSON) ?: return
                runCatching { json.decodeFromString(VpnState.serializer(), raw) }
                    .onSuccess { _state.value = it }
            }
        }
    }

    private val replyMessenger = Messenger(replyHandler)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            messenger = binder?.let { Messenger(it) }
            bound = true
            val target = messenger
            pendingBind?.complete(target ?: throw IllegalStateException("no binder"))
            pendingBind = null
            if (target != null) {
                runCatching {
                    target.send(Message.obtain(null, VpnProtocol.MSG_REGISTER).apply {
                        replyTo = replyMessenger
                    })
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            messenger = null
            bound = false
            _state.value = VpnState(phase = VpnPhase.IDLE.name)
        }

        override fun onBindingDied(name: ComponentName?) {
            messenger = null
            bound = false
            _state.value = VpnState(phase = VpnPhase.IDLE.name, error = "vpn process died")
        }
    }

    /** Returns the system consent intent, or null when the app is already authorised. */
    fun consentIntent(): Intent? = runCatching { VpnService.prepare(context) }.getOrNull()

    suspend fun connect(candidates: List<Node>, options: VpnRuntimeOptions) {
        val target = ensureMessenger() ?: throw IllegalStateException("vpn service unavailable")
        val payload = Bundle().apply {
            putString(
                VpnProtocol.KEY_CANDIDATES_JSON,
                json.encodeToString(ListSerializer(Node.serializer()), candidates),
            )
            putString(VpnProtocol.KEY_OPTIONS_JSON, json.encodeToString(VpnRuntimeOptions.serializer(), options))
        }
        _state.value = VpnState(phase = VpnPhase.PREPARING.name, nodeLabel = candidates.firstOrNull()?.displayName ?: "")
        target.send(Message.obtain(null, VpnProtocol.MSG_CONNECT).apply {
            data = payload
            replyTo = replyMessenger
        })
    }

    fun disconnect() {
        runCatching {
            messenger?.send(Message.obtain(null, VpnProtocol.MSG_DISCONNECT))
        }
        _state.value = VpnState(phase = VpnPhase.IDLE.name)
    }

    fun attach() {
        if (bound) return
        val intent = Intent(context, SubRunnerVpnService::class.java)
        runCatching { context.startForegroundService(intent) }
        runCatching {
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }
    }

    fun detach() {
        val wasBound = bound
        bound = false
        messenger = null
        if (wasBound) runCatching { context.unbindService(connection) }
    }

    private suspend fun ensureMessenger(): Messenger? {
        messenger?.let { return it }
        val deferred = CompletableDeferred<Messenger>()
        pendingBind = deferred
        val intent = Intent(context, SubRunnerVpnService::class.java)
        runCatching { context.startForegroundService(intent) }
        if (!bound) {
            bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
                .getOrDefault(false)
        }
        return try {
            withTimeout(BIND_TIMEOUT_MS) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            pendingBind = null
            null
        }
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 6_000L
    }
}
