package ir.subrunner.domain

import kotlinx.serialization.Serializable

/** Proxy protocols supported by SubRunner v1. */
@Serializable
enum class NodeProtocol(val uriScheme: String) {
    VLESS("vless"),
    VMESS("vmess"),
    TROJAN("trojan"),
    SHADOWSOCKS("ss"),
    HYSTERIA2("hysteria2"),
    TUIC("tuic"),
    ANYTLS("anytls"),
    SOCKS("socks"),
    HTTP("http"),
    ;

    val display: String
        get() = when (this) {
            VLESS -> "VLESS"
            VMESS -> "VMess"
            TROJAN -> "Trojan"
            SHADOWSOCKS -> "Shadowsocks"
            HYSTERIA2 -> "Hysteria2"
            TUIC -> "TUIC v5"
            ANYTLS -> "AnyTLS"
            SOCKS -> "SOCKS5"
            HTTP -> "HTTP"
        }

    /** Hysteria2 and TUIC are QUIC based, so a TCP reachability probe is meaningless. */
    val isQuic: Boolean
        get() = this == HYSTERIA2 || this == TUIC
}

/** Stream transport used by the outbound. */
@Serializable
enum class Transport(val engineType: String) {
    TCP(""),
    WS("ws"),
    GRPC("grpc"),
    HTTP("http"),
    HTTPUPGRADE("httpupgrade"),
}

/** Security layer of the outbound. */
@Serializable
enum class Security {
    NONE,
    TLS,
    REALITY,
}

/**
 * Canonical, engine independent representation of a single proxy configuration.
 *
 * Only functional fields participate in [fingerprint]; the remark (display name) does not,
 * so the same server advertised under different names deduplicates to one Node.
 */
@Serializable
data class Node(
    val protocol: NodeProtocol,
    val host: String,
    val port: Int,
    val credential: String = "",
    val transport: Transport = Transport.TCP,
    val security: Security = Security.NONE,
    val sni: String? = null,
    val alpn: List<String> = emptyList(),
    /** uTLS fingerprint id (chrome, firefox, safari, ...). */
    val utlsFingerprint: String? = null,
    val realityPublicKey: String? = null,
    val realityShortId: String? = null,
    val flow: String? = null,
    val path: String? = null,
    val hostHeader: String? = null,
    val httpHosts: List<String> = emptyList(),
    val serviceName: String? = null,
    val cipher: String? = null,
    val alterId: Int = 0,
    val obfsType: String? = null,
    val obfsPassword: String? = null,
    val insecure: Boolean = false,
    val certificatePinSha256: String? = null,
    val remark: String = "",
    val rawUri: String = "",
) {
    val endpoint: String get() = if (host.contains(':')) "[$host]:$port" else "$host:$port"

    /** Stable SHA-256 over every functional field; excludes remark and input ordering. */
    val fingerprint: String by lazy {
        Fingerprint.of(this)
    }

    /** Engine outbound tag derived from the fingerprint, never from the remark. */
    val engineTag: String get() = "n_" + fingerprint.take(12)

    /** Safe display label: sanitized remark (<=60 chars) or proto-host:port. */
    val displayName: String
        get() {
            val clean = Sanitized.remark(remark)
            return if (clean.isNotBlank()) clean else "${protocol.uriScheme}-$endpoint"
        }
}

/** Deterministic canonical serialisation used to compute the fingerprint. */
internal object Fingerprint {
    fun of(node: Node): String {
        val canonical = buildString {
            append(node.protocol.name).append('\u001f')
            append(node.host.lowercase()).append('\u001f')
            append(node.port).append('\u001f')
            append(node.credential).append('\u001f')
            append(node.transport.name).append('\u001f')
            append(node.security.name).append('\u001f')
            append(node.sni.orEmpty().lowercase()).append('\u001f')
            append(node.alpn.joinToString(",")).append('\u001f')
            append(node.utlsFingerprint.orEmpty().lowercase()).append('\u001f')
            append(node.realityPublicKey.orEmpty()).append('\u001f')
            append(node.realityShortId.orEmpty().lowercase()).append('\u001f')
            append(node.flow.orEmpty()).append('\u001f')
            append(node.path.orEmpty()).append('\u001f')
            append(node.hostHeader.orEmpty().lowercase()).append('\u001f')
            append(node.httpHosts.joinToString(",") { it.lowercase() }).append('\u001f')
            append(node.serviceName.orEmpty()).append('\u001f')
            append(node.cipher.orEmpty().lowercase()).append('\u001f')
            append(node.alterId).append('\u001f')
            append(node.obfsType.orEmpty().lowercase()).append('\u001f')
            append(node.obfsPassword.orEmpty()).append('\u001f')
            append(if (node.insecure) "1" else "0").append('\u001f')
            append(node.certificatePinSha256.orEmpty().lowercase())
        }
        return Hashing.sha256Hex(canonical.toByteArray(Charsets.UTF_8))
    }
}
