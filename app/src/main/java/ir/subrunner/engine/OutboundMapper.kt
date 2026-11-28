package ir.subrunner.engine

import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.domain.Sanitized
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Bidirectional mapping between the canonical [Node] and a sing-box outbound object.
 *
 * The tester (:tester process) and the VPN runtime (:vpn process) both consume the exact same
 * mapper output, which is what makes "a Node is PASSED only through the engine that will run it"
 * a structural property of this codebase rather than a promise.
 */
object OutboundMapper {

    fun engineType(protocol: NodeProtocol): String = when (protocol) {
        NodeProtocol.VLESS -> "vless"
        NodeProtocol.VMESS -> "vmess"
        NodeProtocol.TROJAN -> "trojan"
        NodeProtocol.SHADOWSOCKS -> "shadowsocks"
        NodeProtocol.HYSTERIA2 -> "hysteria2"
        NodeProtocol.TUIC -> "tuic"
        NodeProtocol.ANYTLS -> "anytls"
        NodeProtocol.SOCKS -> "socks"
        NodeProtocol.HTTP -> "http"
    }

    fun toJson(node: Node, tag: String = node.engineTag): JsonObject = buildJsonObject {
        put("type", engineType(node.protocol))
        put("tag", tag)
        put("server", node.host)
        put("server_port", node.port)

        when (node.protocol) {
            NodeProtocol.VLESS -> {
                put("uuid", node.credential)
                node.flow?.let { put("flow", it) }
                put("packet_encoding", "xudp")
            }
            NodeProtocol.VMESS -> {
                put("uuid", node.credential)
                put("security", node.cipher?.takeIf { it.isNotBlank() } ?: "auto")
                put("alter_id", node.alterId)
                put("packet_encoding", "xudp")
            }
            NodeProtocol.TROJAN -> put("password", node.credential)
            NodeProtocol.SHADOWSOCKS -> {
                put("method", node.cipher ?: "aes-256-gcm")
                put("password", node.credential)
            }
            NodeProtocol.HYSTERIA2 -> {
                put("password", node.credential)
                node.obfsType?.let { obfs ->
                    putJsonObjectHelper("obfs") {
                        put("type", obfs)
                        node.obfsPassword?.let { put("password", it) }
                    }
                }
            }
            NodeProtocol.TUIC -> {
                val uuid = node.credential.substringBefore(':')
                val password = node.credential.substringAfter(':', "")
                put("uuid", uuid)
                put("password", password)
                put("congestion_control", "bbr")
                put("udp_relay_mode", "native")
                put("udp_over_stream", false)
                put("zero_rtt_handshake", false)
            }
            NodeProtocol.ANYTLS -> put("password", node.credential)
            NodeProtocol.SOCKS -> {
                put("version", "5")
                val user = node.credential.substringBefore(':')
                val password = node.credential.substringAfter(':', "")
                if (user.isNotEmpty()) put("username", user)
                if (password.isNotEmpty()) put("password", password)
            }
            NodeProtocol.HTTP -> {
                val user = node.credential.substringBefore(':')
                val password = node.credential.substringAfter(':', "")
                if (user.isNotEmpty()) put("username", user)
                if (password.isNotEmpty()) put("password", password)
            }
        }

        buildTls(node)?.let { put("tls", it) }
        buildTransport(node)?.let { put("transport", it) }
    }

    private fun JsonObjectBuilder.putJsonObjectHelper(key: String, block: JsonObjectBuilder.() -> Unit) {
        put(key, buildJsonObject(block))
    }

    private fun buildTls(node: Node): JsonObject? {
        if (node.security == Security.NONE) return null
        return buildJsonObject {
            put("enabled", true)
            node.sni?.let { put("server_name", it) }
            if (node.insecure) put("insecure", true)
            node.certificatePinSha256?.let {
                put("certificate_public_key_sha256", buildJsonArray { add(JsonPrimitive(it)) })
            }
            if (node.alpn.isNotEmpty()) {
                put("alpn", buildJsonArray { node.alpn.forEach { add(JsonPrimitive(it)) } })
            }
            if (node.protocol == NodeProtocol.TUIC && node.alpn.isEmpty()) {
                put("alpn", buildJsonArray { add(JsonPrimitive("h3")) })
            }
            val fingerprint = node.utlsFingerprint?.takeIf { it.isNotBlank() }
                ?: if (node.security == Security.REALITY) "chrome" else null
            if (fingerprint != null) {
                put("utls", buildJsonObject {
                    put("enabled", true)
                    put("fingerprint", fingerprint)
                })
            }
            if (node.security == Security.REALITY) {
                put("reality", buildJsonObject {
                    put("enabled", true)
                    put("public_key", node.realityPublicKey ?: "")
                    put("short_id", node.realityShortId ?: "")
                })
            }
        }
    }

    private fun buildTransport(node: Node): JsonObject? {
        if (node.transport == Transport.TCP) return null
        return buildJsonObject {
            put("type", node.transport.engineType)
            when (node.transport) {
                Transport.WS -> {
                    node.path?.let { put("path", it) }
                    val host = node.hostHeader
                    if (!host.isNullOrBlank()) {
                        put("headers", buildJsonObject { put("Host", host) })
                    }
                }
                Transport.GRPC -> {
                    put("service_name", node.serviceName ?: "")
                }
                Transport.HTTP -> {
                    node.path?.let { put("path", it) }
                    val hosts = when {
                        node.httpHosts.isNotEmpty() -> node.httpHosts
                        !node.hostHeader.isNullOrBlank() -> listOf(node.hostHeader!!)
                        else -> emptyList()
                    }
                    if (hosts.isNotEmpty()) {
                        put("host", buildJsonArray { hosts.forEach { add(JsonPrimitive(it)) } })
                    }
                }
                Transport.HTTPUPGRADE -> {
                    node.path?.let { put("path", it) }
                    node.hostHeader?.let { put("host", it) }
                }
                Transport.TCP -> Unit
            }
        }
    }

    // ------------------------------------------------------------------ reverse mapping

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()

    private fun JsonObject.bool(key: String): Boolean {
        val value = (this[key] as? JsonPrimitive)?.content?.lowercase() ?: return false
        return value == "true" || value == "1"
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    /** Maps a sing-box outbound object (from a user JSON feed) back onto the canonical model. */
    fun fromJson(outbound: JsonObject): ParseOutcome {
        val type = outbound.str("type")?.lowercase() ?: return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL, "missing type")
        val protocol = when (type) {
            "vless" -> NodeProtocol.VLESS
            "vmess" -> NodeProtocol.VMESS
            "trojan" -> NodeProtocol.TROJAN
            "shadowsocks" -> NodeProtocol.SHADOWSOCKS
            "hysteria2", "hy2" -> NodeProtocol.HYSTERIA2
            "tuic" -> NodeProtocol.TUIC
            "anytls" -> NodeProtocol.ANYTLS
            "socks" -> NodeProtocol.SOCKS
            "http", "https" -> NodeProtocol.HTTP
            "wireguard" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_WIREGUARD)
            "direct", "block", "dns", "selector", "urltest", "tor", "ssh", "shadowtls", "wireguard-endpoint" ->
                return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL, type)
            else -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL, type)
        }
        val server = outbound.str("server") ?: return ParseOutcome.Rejected(ReasonCode.MISSING_HOST)
        val port = outbound.int("server_port") ?: return ParseOutcome.Rejected(ReasonCode.INVALID_PORT)
        val tls = outbound.obj("tls")
        val transportObj = outbound.obj("transport")
        val transport = when (transportObj?.str("type")?.lowercase()) {
            null, "" -> Transport.TCP
            "ws" -> Transport.WS
            "grpc" -> Transport.GRPC
            "http", "h2" -> Transport.HTTP
            "httpupgrade" -> Transport.HTTPUPGRADE
            "quic" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_TRANSPORT, "quic")
            else -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_TRANSPORT, transportObj.str("type") ?: "")
        }
        val reality = tls?.obj("reality")
        val security = when {
            reality != null && reality.bool("enabled") -> Security.REALITY
            tls != null && tls.bool("enabled") -> Security.TLS
            protocol == NodeProtocol.TROJAN || protocol == NodeProtocol.HYSTERIA2 || protocol == NodeProtocol.TUIC ||
                protocol == NodeProtocol.ANYTLS -> Security.TLS
            else -> Security.NONE
        }
        val alpn = (tls?.get("alpn") as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val credential = when (protocol) {
            NodeProtocol.VLESS, NodeProtocol.VMESS -> outbound.str("uuid") ?: ""
            NodeProtocol.SHADOWSOCKS -> outbound.str("password") ?: ""
            NodeProtocol.TUIC -> {
                val uuid = outbound.str("uuid") ?: ""
                val password = outbound.str("password") ?: ""
                if (uuid.isEmpty() || password.isEmpty()) "" else "$uuid:$password"
            }
            NodeProtocol.SOCKS, NodeProtocol.HTTP -> {
                val user = outbound.str("username") ?: ""
                val password = outbound.str("password") ?: ""
                if (user.isEmpty()) "" else "$user:$password"
            }
            else -> outbound.str("password") ?: ""
        }

        val node = Node(
            protocol = protocol,
            host = server,
            port = port,
            credential = credential,
            transport = transport,
            security = security,
            sni = tls?.str("server_name"),
            alpn = alpn,
            utlsFingerprint = tls?.obj("utls")?.str("fingerprint"),
            realityPublicKey = reality?.str("public_key"),
            realityShortId = reality?.str("short_id"),
            flow = outbound.str("flow"),
            path = transportObj?.str("path"),
            hostHeader = (transportObj?.obj("headers")?.str("Host")),
            serviceName = transportObj?.str("service_name"),
            cipher = outbound.str("method") ?: outbound.str("security"),
            alterId = outbound.int("alter_id") ?: 0,
            obfsType = outbound.obj("obfs")?.str("type"),
            obfsPassword = outbound.obj("obfs")?.str("password"),
            insecure = tls?.bool("insecure") ?: false,
            remark = Sanitized.remark(outbound.str("tag")),
            rawUri = "",
        )
        if (node.credential.isEmpty()) {
            return ParseOutcome.Rejected(ReasonCode.MISSING_CREDENTIAL, type)
        }
        return ParseOutcome.Accepted(node)
    }
}
