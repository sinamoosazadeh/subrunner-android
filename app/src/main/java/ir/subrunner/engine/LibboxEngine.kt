package ir.subrunner.engine

import io.nekohasekai.libbox.Libbox
import ir.subrunner.domain.Node

/**
 * Production [ProxyEngine] backed by the official libbox native library built from pinned
 * sing-box source (see native/libbox.lock and docs/BUILD_PROVENANCE.md).
 */
class LibboxEngine : ProxyEngine {

    override val version: String
        get() = runCatching { Libbox.version() }.getOrDefault("unknown")

    override fun validate(configJson: String): EngineValidation = try {
        Libbox.checkConfig(configJson)
        EngineValidation.Ok
    } catch (e: Exception) {
        EngineValidation.Invalid(describe(e))
    }

    override fun buildProbeConfig(node: Node, inbound: ProbeInbound): String =
        ConfigBuilder.probeConfig(node, inbound)

    override fun buildVpnConfig(node: Node, options: VpnConfigOptions): String =
        ConfigBuilder.vpnConfig(node, options)

    override fun buildVpnConfig(nodes: List<Node>, options: VpnConfigOptions): String =
        ConfigBuilder.vpnConfig(nodes, options)

    private fun describe(e: Exception): String {
        val message = e.message ?: e.javaClass.simpleName
        return message.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "engine rejected config"
    }

    companion object {
        /** Converted engine error text into a stable failure code. */
        fun classifyEngineError(message: String?): ir.subrunner.domain.FailCode {
            val text = message?.lowercase().orEmpty()
            return when {
                text.contains("reality") -> ir.subrunner.domain.FailCode.REALITY_FAIL
                text.contains("tls") || text.contains("certificate") -> ir.subrunner.domain.FailCode.TLS_FAIL
                text.contains("decode config") || text.contains("unknown field") ||
                    text.contains("missing") || text.contains("invalid") -> ir.subrunner.domain.FailCode.ENGINE_REJECTED_CONFIG
                text.contains("timeout") -> ir.subrunner.domain.FailCode.TIMEOUT
                else -> ir.subrunner.domain.FailCode.ENGINE_REJECTED_CONFIG
            }
        }
    }
}
