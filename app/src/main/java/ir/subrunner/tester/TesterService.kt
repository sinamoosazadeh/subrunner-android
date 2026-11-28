package ir.subrunner.tester

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import ir.subrunner.domain.Node
import ir.subrunner.engine.LibboxEngine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Bound service running in the `:tester` process.
 *
 * Restartable by design: if this process dies, probes die with it and the UI process simply
 * re-binds. Cancelling a run only tears down this process' engine sessions.
 */
class TesterService : Service() {

    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var engine: TesterEngine

    private val messenger: Messenger by lazy {
        Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    TesterProtocol.MSG_TEST_BATCH -> startBatch(msg)
                    TesterProtocol.MSG_CANCEL -> engine.cancel()
                    TesterProtocol.MSG_PING -> reply(msg.replyTo, Message.obtain(null, TesterProtocol.MSG_PONG).apply {
                        data = Bundle().apply { putInt("pid", Process.myPid()) }
                    })
                    else -> super.handleMessage(msg)
                }
            }
        })
    }

    override fun onCreate() {
        super.onCreate()
        engine = TesterEngine(applicationContext, LibboxEngine()) { event -> publish(event) }
        Log.i(TAG, "tester process ${Process.myPid()} ready")
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        runCatching { engine.close() }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun startBatch(msg: Message) {
        val data = msg.data ?: return
        val requestId = data.getInt(TesterProtocol.KEY_REQUEST_ID)
        val stage = data.getInt(TesterProtocol.KEY_STAGE, 2)
        val nodesJson = data.getString(TesterProtocol.KEY_NODES_JSON) ?: return
        val settingsJson = data.getString(TesterProtocol.KEY_SETTINGS_JSON) ?: "{}"
        val nodes: List<Node> = try {
            json.decodeFromString(ListSerializer(Node.serializer()), nodesJson)
        } catch (e: Exception) {
            reply(msg.replyTo, Message.obtain(null, TesterProtocol.MSG_ERROR).apply {
                this.data = Bundle().apply { putString(TesterProtocol.KEY_MESSAGE, "bad node payload") }
            })
            return
        }
        val settings = try {
            json.decodeFromString(TesterSettings.serializer(), settingsJson)
        } catch (e: Exception) {
            TesterSettings()
        }
        currentReplyTo = msg.replyTo
        currentRequestId = requestId
        engine.startBatch(requestId, nodes, stage, settings)
    }

    private var currentReplyTo: Messenger? = null
    private var currentRequestId = 0

    private fun publish(event: TesterEvent) {
        val target = currentReplyTo ?: return
        val message = when (event) {
            is TesterEvent.Result -> Message.obtain(null, TesterProtocol.MSG_RESULT).apply {
                data = Bundle().apply {
                    putInt(TesterProtocol.KEY_REQUEST_ID, currentRequestId)
                    putInt(TesterProtocol.KEY_NODE_INDEX, event.nodeIndex)
                    putInt(TesterProtocol.KEY_STAGE, event.stage)
                    putBoolean(TesterProtocol.KEY_OK, event.ok)
                    putString(TesterProtocol.KEY_FAIL_CODE, event.failCode?.name)
                    putLong(TesterProtocol.KEY_TTFB_MS, event.ttfbMs ?: -1)
                    putLong(TesterProtocol.KEY_TOTAL_MS, event.totalMs ?: -1)
                    putString(TesterProtocol.KEY_ENDPOINT, event.endpoint)
                    putInt(TesterProtocol.KEY_KBPS, event.kbps ?: -1)
                    putString(TesterProtocol.KEY_ENGINE_VERSION, event.engineVersion)
                    putString(TesterProtocol.KEY_MESSAGE, event.note)
                }
            }
            is TesterEvent.Progress -> Message.obtain(null, TesterProtocol.MSG_PROGRESS).apply {
                data = Bundle().apply {
                    putInt(TesterProtocol.KEY_REQUEST_ID, currentRequestId)
                    putInt(TesterProtocol.KEY_TESTED, event.tested)
                    putInt(TesterProtocol.KEY_TOTAL, event.total)
                    putInt(TesterProtocol.KEY_PASSED, event.passed)
                }
            }
            is TesterEvent.Done -> Message.obtain(null, TesterProtocol.MSG_DONE).apply {
                data = Bundle().apply {
                    putInt(TesterProtocol.KEY_REQUEST_ID, currentRequestId)
                    putInt(TesterProtocol.KEY_TESTED, event.tested)
                    putInt(TesterProtocol.KEY_PASSED, event.passed)
                    putBoolean("cancelled", event.cancelled)
                }
            }
            is TesterEvent.Error -> Message.obtain(null, TesterProtocol.MSG_ERROR).apply {
                data = Bundle().apply {
                    putInt(TesterProtocol.KEY_REQUEST_ID, currentRequestId)
                    putString(TesterProtocol.KEY_MESSAGE, event.message)
                }
            }
        }
        runCatching { target.send(message) }
            .onFailure { Log.w(TAG, "reply failed: ${it.javaClass.simpleName}") }
    }

    private fun reply(messenger: Messenger?, message: Message) {
        messenger?.let { runCatching { it.send(message) } }
    }

    companion object {
        private const val TAG = "SubRunnerTesterSvc"
    }
}
