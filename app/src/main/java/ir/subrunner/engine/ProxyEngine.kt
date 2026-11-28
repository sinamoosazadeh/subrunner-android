package ir.subrunner.engine

import ir.subrunner.domain.Node

/** Result of asking the real engine to parse/validate a configuration document. */
sealed interface EngineValidation {
    data object Ok : EngineValidation

    data class Invalid(val message: String) : EngineValidation
}

/**
 * The one and only production engine contract.
 *
 * The tester and the VPN runtime both resolve this interface to the same implementation, so a
 * Node cannot be marked PASSED by an engine or a configuration path different from the one that
 * will carry the user's traffic.
 */
interface ProxyEngine {
    /** Real upstream engine version reported by the native library (e.g. "1.14.6"). */
    val version: String

    /** Runs the engine's own configuration parser over [configJson]. */
    fun validate(configJson: String): EngineValidation

    /** Loopback SOCKS5 + candidate outbound, used by the tester process only. */
    fun buildProbeConfig(node: Node, inbound: ProbeInbound): String

    /** TUN inbound + candidate outbound, used by the VPN process only. */
    fun buildVpnConfig(node: Node, options: VpnConfigOptions): String

    /** TUN inbound + ordered failover candidates (engine `urltest`), used by the VPN process. */
    fun buildVpnConfig(nodes: List<Node>, options: VpnConfigOptions): String
}
