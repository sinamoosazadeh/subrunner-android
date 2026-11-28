package ir.subrunner.tester

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import ir.subrunner.domain.FailCode
import ir.subrunner.domain.Node
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Application-side client for the isolated `:tester` process.
 *
 * The batch payload is transferred through [Messenger] (never a file or a world-readable channel),
 * and every result carries the engine version reported by the tester process.
 */
class TesterClient(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    fun testBatch(
        nodes: List<Node>,
        stage: Int,
        settings: TesterSettings,
        requestId: Int = nextRequestId(),
    ): Flow<TesterEvent> = callbackFlow {
        if (nodes.isEmpty()) {
            trySend(TesterEvent.Done(0, 0, false))
            close()
            return@callbackFlow
        }
        val payload = Bundle().apply {
            putInt(TesterProtocol.KEY_REQUEST_ID, requestId)
            putInt(TesterProtocol.KEY_STAGE, stage)
            putString(TesterProtocol.KEY_NODES_JSON, json.encodeToString(ListSerializer(Node.serializer()), nodes))
            putString(TesterProtocol.KEY_SETTINGS_JSON, json.encodeToString(TesterSettings.serializer(), settings))
        }
        val batchMessage = Message.obtain(null, TesterProtocol.MSG_TEST_BATCH).apply { data = payload }

        val replyHandler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    TesterProtocol.MSG_RESULT -> {
                        val data = msg.data
                        if (data.getInt(TesterProtocol.KEY_REQUEST_ID) != requestId) return
                        trySend(
                            TesterEvent.Result(
                                nodeIndex = data.getInt(TesterProtocol.KEY_NODE_INDEX),
                                ok = data.getBoolean(TesterProtocol.KEY_OK),
                                stage = data.getInt(TesterProtocol.KEY_STAGE),
                                failCode = data.getString(TesterProtocol.KEY_FAIL_CODE)?.let { name ->
                                    runCatching { FailCode.valueOf(name) }.getOrNull()
                                },
                                ttfbMs = data.getLong(TesterProtocol.KEY_TTFB_MS).takeIf { it >= 0 },
                                totalMs = data.getLong(TesterProtocol.KEY_TOTAL_MS).takeIf { it >= 0 },
                                endpoint = data.getString(TesterProtocol.KEY_ENDPOINT),
                                kbps = data.getInt(TesterProtocol.KEY_KBPS).takeIf { it >= 0 },
                                engineVersion = data.getString(TesterProtocol.KEY_ENGINE_VERSION) ?: "unknown",
                                note = data.getString(TesterProtocol.KEY_MESSAGE) ?: "",
                            ),
                        )
                    }
                    TesterProtocol.MSG_PROGRESS -> {
                        val data = msg.data
                        if (data.getInt(TesterProtocol.KEY_REQUEST_ID) != requestId) return
                        trySend(
                            TesterEvent.Progress(
                                tested = data.getInt(TesterProtocol.KEY_TESTED),
                                total = data.getInt(TesterProtocol.KEY_TOTAL),
                                passed = data.getInt(TesterProtocol.KEY_PASSED),
                            ),
                        )
                    }
                    TesterProtocol.MSG_DONE -> {
                        val data = msg.data
                        if (data.getInt(TesterProtocol.KEY_REQUEST_ID) != requestId) return
                        trySend(
                            TesterEvent.Done(
                                tested = data.getInt(TesterProtocol.KEY_TESTED),
                                passed = data.getInt(TesterProtocol.KEY_PASSED),
                                cancelled = data.getBoolean("cancelled"),
                            ),
                        )
                        close()
                    }
                    TesterProtocol.MSG_ERROR -> {
                        val data = msg.data
                        if (data.getInt(TesterProtocol.KEY_REQUEST_ID) != requestId) return
                        trySend(TesterEvent.Error(data.getString(TesterProtocol.KEY_MESSAGE) ?: "tester error"))
                        close()
                    }
                    else -> super.handleMessage(msg)
                }
            }
        }
        val replyMessenger = Messenger(replyHandler)
        var bound = false
        var serviceMessenger: Messenger? = null

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null) {
                    trySend(TesterEvent.Error("tester binder unavailable"))
                    close()
                    return
                }
                val messenger = Messenger(binder)
                serviceMessenger = messenger
                batchMessage.replyTo = replyMessenger
                val sent = runCatching { messenger.send(batchMessage) }.isSuccess
                if (!sent) {
                    trySend(TesterEvent.Error("tester unreachable"))
                    close()
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                trySend(TesterEvent.Error("tester process died"))
                close()
            }

            override fun onBindingDied(name: ComponentName?) {
                trySend(TesterEvent.Error("tester binding died"))
                close()
            }
        }

        val intent = Intent(context, TesterService::class.java)
        bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .getOrDefault(false)
        if (!bound) {
            trySend(TesterEvent.Error("cannot bind tester service"))
            close()
        }

        awaitClose {
            runCatching {
                serviceMessenger?.send(Message.obtain(null, TesterProtocol.MSG_CANCEL).apply {
                    data = Bundle().apply { putInt(TesterProtocol.KEY_REQUEST_ID, requestId) }
                })
            }
            if (bound) runCatching { context.unbindService(connection) }
        }
    }

    companion object {
        private val counter = java.util.concurrent.atomic.AtomicInteger(1)

        fun nextRequestId(): Int = counter.getAndIncrement()
    }
}
