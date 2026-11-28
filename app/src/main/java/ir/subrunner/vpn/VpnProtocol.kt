package ir.subrunner.vpn

import kotlinx.serialization.Serializable

/** Messenger protocol between the UI process and the isolated :vpn process. */
object VpnProtocol {
    const val MSG_CONNECT = 1
    const val MSG_DISCONNECT = 2
    const val MSG_QUERY = 3
    const val MSG_STATE = 4
    const val MSG_LOG = 5
    const val MSG_REGISTER = 6
    const val MSG_RESTART = 7

    const val KEY_CANDIDATES_JSON = "candidates"
    const val KEY_OPTIONS_JSON = "options"
    const val KEY_STATE_JSON = "state"
    const val KEY_MESSAGE = "message"
}

enum class VpnPhase {
    IDLE,
    PREPARING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

@Serializable
data class VpnState(
    val phase: String = VpnPhase.IDLE.name,
    val nodeLabel: String = "",
    val candidates: Int = 0,
    val since: Long = 0,
    val engineVersion: String = "",
    val error: String = "",
    val rxBytes: Long = 0,
    val txBytes: Long = 0,
    val upstream: String = "",
    val failover: Boolean = false,
)

/** Settings the VPN process needs; serialized across the process boundary. */
@Serializable
data class VpnRuntimeOptions(
    val mtu: Int = 9000,
    val ipv6Policy: String = "PREFER_IPV4",
    val dnsType: String = "HTTPS",
    val dnsServer: String = "1.1.1.1",
    val strictRoute: Boolean = false,
    val probeUrl: String = "https://cp.cloudflare.com/generate_204",
    val excludedPackages: List<String> = emptyList(),
)
