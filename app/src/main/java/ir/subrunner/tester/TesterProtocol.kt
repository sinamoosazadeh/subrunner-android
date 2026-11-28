package ir.subrunner.tester

import ir.subrunner.domain.NetworkClass

/** Messenger protocol between the UI process and the isolated :tester process. */
object TesterProtocol {
    const val MSG_TEST_BATCH = 1
    const val MSG_CANCEL = 2
    const val MSG_RESULT = 3
    const val MSG_PROGRESS = 4
    const val MSG_DONE = 5
    const val MSG_ERROR = 6
    const val MSG_PONG = 7
    const val MSG_PING = 8

    const val KEY_NODES_JSON = "nodes"
    const val KEY_SETTINGS_JSON = "settings"
    const val KEY_STAGE = "stage"
    const val KEY_REQUEST_ID = "request_id"
    const val KEY_NODE_INDEX = "node_index"
    const val KEY_OK = "ok"
    const val KEY_FAIL_CODE = "fail_code"
    const val KEY_TTFB_MS = "ttfb_ms"
    const val KEY_TOTAL_MS = "total_ms"
    const val KEY_ENDPOINT = "endpoint"
    const val KEY_KBPS = "kbps"
    const val KEY_ENGINE_VERSION = "engine_version"
    const val KEY_TESTED = "tested"
    const val KEY_TOTAL = "total"
    const val KEY_PASSED = "passed"
    const val KEY_MESSAGE = "message"
    const val KEY_NETWORK_CLASS = "network_class"
    const val KEY_CONFIRMATION = "confirmation"

    fun networkClassOf(value: String?): NetworkClass = when (value) {
        NetworkClass.WIFI.name -> NetworkClass.WIFI
        NetworkClass.CELL.name -> NetworkClass.CELL
        else -> NetworkClass.OTHER
    }
}
