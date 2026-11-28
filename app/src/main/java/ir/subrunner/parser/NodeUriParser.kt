package ir.subrunner.parser

import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.domain.Sanitized
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Single entry point for parsing one candidate proxy URI.
 *
 * Every parser is total: malformed, hostile or simply unknown input is converted into a
 * [ParseOutcome.Rejected] with a stable reason code. Nothing thrown by this file may escape,
 * which is what makes the 1M-input fuzz campaign able to assert "zero parser crashes".
 */
object NodeUriParser {

    private const val MAX_URI_LENGTH = 8192

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val SS_METHODS = setOf(
        "none",
        "aes-128-gcm", "aes-192-gcm", "aes-256-gcm",
        "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
        // legacy stream ciphers, still offered by sing-box
        "aes-128-ctr", "aes-192-ctr", "aes-256-ctr",
        "aes-128-cfb", "aes-192-cfb", "aes-256-cfb",
        "rc4-md5", "chacha20-ietf", "xchacha20",
    )

    private class ParseFailure(val reason: ReasonCode, val detail: String = "") : Exception(detail)

    private fun fail(reason: ReasonCode, detail: String = ""): Nothing = throw ParseFailure(reason, detail)

    fun schemeOf(uri: String): String {
        val trimmed = uri.trim()
        val index = trimmed.indexOf("://")
        if (index <= 0 || index > 16) return ""
        return trimmed.substring(0, index).lowercase()
    }

    /**
     * @param allowOptInProtocols SOCKS5/HTTP proxies are optional and disabled by default
     *        (Section 4.3 of the specification).
     */
    fun parse(rawUri: String, allowOptInProtocols: Boolean = false): ParseOutcome {
        val uri = rawUri.trim().trim('\uFEFF')
        if (uri.isEmpty()) return ParseOutcome.Rejected(ReasonCode.EMPTY_INPUT)
        if (uri.length > MAX_URI_LENGTH) return ParseOutcome.Rejected(ReasonCode.INVALID_URI, "uri too long")
        return try {
            when (val scheme = schemeOf(uri)) {
                "vless" -> parseVless(uri)
                "vmess" -> parseVmess(uri)
                "trojan", "trojan-go" -> parseTrojan(uri)
                "ss", "shadowsocks" -> parseShadowsocks(uri)
                "hysteria2", "hy2" -> parseHysteria2(uri)
                "tuic" -> parseTuic(uri)
                "anytls" -> parseAnyTls(uri)
                "socks", "socks5" -> if (allowOptInProtocols) {
                    parseSocks(uri)
                } else {
                    ParseOutcome.Rejected(ReasonCode.OPT_IN_PROTOCOL_DISABLED, "socks")
                }
                "http", "https" -> if (allowOptInProtocols) {
                    parseHttpProxy(uri)
                } else {
                    ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SCHEME, "http")
                }
                "ssr" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SSR)
                "juicity" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_JUICITY)
                "snell" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SNELL)
                "mieru" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_MIERU)
                "mtproto", "tg" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_MTPROTO)
                "wireguard", "wg" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_WIREGUARD)
                "hysteria" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_HYSTERIA_V1)
                "naive+https", "naive+quic", "naive" -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_NAIVE)
                else -> ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SCHEME, scheme)
            }
        } catch (failure: ParseFailure) {
            ParseOutcome.Rejected(failure.reason, failure.detail)
        } catch (t: Throwable) {
            // Total parser: never propagate, always classify.
            ParseOutcome.Rejected(ReasonCode.INVALID_URI, t.javaClass.simpleName)
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun split(uri: String): SplitUri = UriTools.split(uri) ?: fail(ReasonCode.INVALID_URI, "cannot split")

    private fun boolFlag(query: Map<String, String>, vararg keys: String): Boolean {
        for (key in keys) {
            val value = query[key] ?: continue
            val normalized = value.lowercase()
            if (normalized == "1" || normalized == "true" || normalized == "yes") return true
        }
        return false
    }

    private fun firstOf(query: Map<String, String>, vararg keys: String): String? {
        for (key in keys) {
            val value = query[key]
            if (!value.isNullOrBlank()) return value.trim()
        }
        return null
    }

    private fun resolveTransport(raw: String?): Transport {
        val value = raw?.trim()?.lowercase().orEmpty()
        return when (value) {
            "", "tcp", "none", "raw" -> Transport.TCP
            "ws", "websocket" -> Transport.WS
            "grpc", "gun" -> Transport.GRPC
            "http", "h2", "h2c" -> Transport.HTTP
            "httpupgrade" -> Transport.HTTPUPGRADE
            "xhttp", "splithttp" -> fail(ReasonCode.UNSUPPORTED_XHTTP)
            "kcp", "mkcp" -> fail(ReasonCode.UNSUPPORTED_TRANSPORT, "kcp")
            "quic" -> fail(ReasonCode.UNSUPPORTED_TRANSPORT, "quic")
            else -> fail(ReasonCode.UNSUPPORTED_TRANSPORT, value)
        }
    }

    private fun resolveSecurity(raw: String?): Security {
        val value = raw?.trim()?.lowercase().orEmpty()
        return when (value) {
            "", "none" -> Security.NONE
            "tls", "xtls" -> Security.TLS
            "reality" -> Security.REALITY
            else -> fail(ReasonCode.UNSUPPORTED_SECURITY, value)
        }
    }

    private fun alpnList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return NodeValidator.validAlpn(parts) ?: fail(ReasonCode.INVALID_ALPN)
    }

    private fun normalizePath(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        if (!NodeValidator.validPath(raw)) fail(ReasonCode.INVALID_PATH)
        val path = if (raw.startsWith('/')) raw else "/$raw"
        return path
    }

    /** Common final validation, host/IP safety classification and warning collection. */
    private fun finish(node: Node): ParseOutcome {
        val host = HostValidator.normalize(node.host) ?: fail(ReasonCode.INVALID_HOST, "unparsable host")
        HostValidator.reasonFor(HostValidator.classify(host))?.let { fail(it, host) }
        if (node.port !in 1..65535) fail(ReasonCode.INVALID_PORT)
        val warnings = mutableListOf<ReasonCode>()
        if (node.insecure) warnings += ReasonCode.WARN_INSECURE_TLS
        if (node.certificatePinSha256 != null) warnings += ReasonCode.WARN_CERTIFICATE_PIN
        if (node.protocol.isQuic) warnings += ReasonCode.WARN_UDP_UNPROBED
        val cleanNode = node.copy(
            host = host,
            remark = Sanitized.remark(node.remark),
            sni = node.sni?.let { Sanitized.text(it, 253).lowercase() }?.takeIf { it.isNotBlank() },
            hostHeader = node.hostHeader?.let { Sanitized.text(it, 253) }?.takeIf { it.isNotBlank() },
        )
        return ParseOutcome.Accepted(cleanNode, warnings.distinct())
    }

    // ------------------------------------------------------------------ vless

    private fun parseVless(uri: String): ParseOutcome {
        val parts = split(uri)
        val uuid = parts.userInfo.trim()
        if (uuid.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        if (!NodeValidator.isUuid(uuid)) fail(ReasonCode.INVALID_UUID)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val q = parts.query
        val transport = resolveTransport(firstOf(q, "type", "network"))
        val security = resolveSecurity(q["security"])

        val rawFlow = NodeValidator.normalizeFlow(q["flow"])
        if (rawFlow == NodeValidator.INVALID_SENTINEL) fail(ReasonCode.INVALID_FLOW)
        if (rawFlow != null && transport != Transport.TCP) fail(ReasonCode.INVALID_FLOW, "flow requires tcp")
        if (rawFlow != null && security == Security.NONE) fail(ReasonCode.INVALID_FLOW, "flow requires tls")

        val sniRaw = firstOf(q, "sni", "peer", "servername")
        if (!NodeValidator.validSni(sniRaw)) fail(ReasonCode.INVALID_SNI)

        var publicKey: String? = null
        var shortId: String? = null
        if (security == Security.REALITY) {
            publicKey = firstOf(q, "pbk", "publickey") ?: fail(ReasonCode.INVALID_REALITY_KEY, "missing pbk")
            if (!NodeValidator.isRealityPublicKey(publicKey)) fail(ReasonCode.INVALID_REALITY_KEY)
            shortId = firstOf(q, "sid", "shortid")
            if (shortId != null && !NodeValidator.isRealityShortId(shortId)) {
                fail(ReasonCode.INVALID_REALITY_SHORT_ID)
            }
            if (sniRaw.isNullOrBlank()) fail(ReasonCode.INVALID_SNI, "reality requires sni")
        }

        val path = if (transport == Transport.WS || transport == Transport.HTTP || transport == Transport.HTTPUPGRADE) {
            normalizePath(q["path"])
        } else {
            null
        }
        val serviceName = if (transport == Transport.GRPC) {
            val raw = firstOf(q, "servicename") ?: q["path"]?.trim()?.trimStart('/')
            if (!NodeValidator.validServiceName(raw)) fail(ReasonCode.INVALID_PATH)
            raw?.takeIf { it.isNotBlank() }
        } else {
            null
        }

        return finish(
            Node(
                protocol = NodeProtocol.VLESS,
                host = parts.host,
                port = port,
                credential = uuid.lowercase(),
                transport = transport,
                security = security,
                sni = sniRaw,
                alpn = alpnList(q["alpn"]),
                utlsFingerprint = firstOf(q, "fp", "fingerprint"),
                realityPublicKey = publicKey,
                realityShortId = shortId,
                flow = rawFlow,
                path = path,
                hostHeader = firstOf(q, "host"),
                serviceName = serviceName,
                insecure = boolFlag(q, "allowinsecure", "insecure"),
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ vmess

    private fun parseVmess(uri: String): ParseOutcome {
        val payload = uri.substringAfter("://").substringBefore('#').trim()
        if (payload.isEmpty()) fail(ReasonCode.INVALID_BASE64, "empty payload")
        val decoded = Base64Codec.decodeText(payload) ?: fail(ReasonCode.INVALID_BASE64)
        val obj: JsonObject = try {
            json.parseToJsonElement(decoded) as JsonObject
        } catch (e: Exception) {
            fail(ReasonCode.INVALID_BASE64, "not a vmess json object")
        }

        fun field(vararg names: String): String? {
            for (name in names) {
                val element = obj[name] ?: continue
                val text = element.jsonPrimitive.content
                if (text.isNotBlank()) return text.trim()
            }
            return null
        }

        val host = field("add", "host") ?: fail(ReasonCode.MISSING_HOST)
        val port = UriTools.parsePort(field("port")) ?: fail(ReasonCode.INVALID_PORT)
        val uuid = field("id") ?: fail(ReasonCode.MISSING_CREDENTIAL)
        if (!NodeValidator.isUuid(uuid)) fail(ReasonCode.INVALID_UUID)
        val cipherRaw = field("scy", "security")?.lowercase()
        val cipher = when (cipherRaw) {
            null, "", "auto", "none", "zero", "aes-128-gcm", "chacha20-poly1305" -> cipherRaw ?: "auto"
            else -> fail(ReasonCode.UNSUPPORTED_CIPHER, cipherRaw)
        }
        val alterId = field("aid")?.toIntOrNull() ?: 0
        if (alterId !in 0..65535) fail(ReasonCode.INVALID_URI, "alterId out of range")
        val transport = resolveTransport(field("net", "network"))
        val tlsRaw = field("tls")?.lowercase()
        val security = when {
            tlsRaw == null || tlsRaw == "" || tlsRaw == "none" -> Security.NONE
            tlsRaw == "tls" || tlsRaw == "xtls" -> Security.TLS
            tlsRaw == "reality" -> fail(ReasonCode.UNSUPPORTED_SECURITY, "vmess+reality")
            else -> fail(ReasonCode.UNSUPPORTED_SECURITY, tlsRaw)
        }
        val hostHeader = field("host")?.takeIf { it.isNotBlank() && it != host }
        val rawPath = field("path")
        val path = when (transport) {
            Transport.WS, Transport.HTTP, Transport.HTTPUPGRADE -> normalizePath(rawPath)
            else -> null
        }
        val serviceName = if (transport == Transport.GRPC) {
            val raw = rawPath?.trim()?.trimStart('/')?.takeIf { it.isNotBlank() }
            if (!NodeValidator.validServiceName(raw)) fail(ReasonCode.INVALID_PATH)
            raw
        } else {
            null
        }
        val sni = field("sni")?.takeIf { it.isNotBlank() }
        if (!NodeValidator.validSni(sni)) fail(ReasonCode.INVALID_SNI)

        return finish(
            Node(
                protocol = NodeProtocol.VMESS,
                host = host,
                port = port,
                credential = uuid.lowercase(),
                transport = transport,
                security = security,
                sni = sni,
                alpn = alpnList(field("alpn")),
                utlsFingerprint = field("fp"),
                path = path,
                hostHeader = hostHeader,
                serviceName = serviceName,
                cipher = cipher,
                alterId = alterId,
                insecure = field("allowinsecure") == "1" || field("verify_cert") == "false",
                remark = field("ps") ?: uri.substringAfter('#', ""),
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ trojan

    private fun parseTrojan(uri: String): ParseOutcome {
        val parts = split(uri)
        val password = parts.userInfo
        if (password.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val q = parts.query
        val transport = resolveTransport(firstOf(q, "type", "network"))
        val sni = firstOf(q, "sni", "peer", "servername")
        if (!NodeValidator.validSni(sni)) fail(ReasonCode.INVALID_SNI)
        val path = if (transport == Transport.WS || transport == Transport.HTTP || transport == Transport.HTTPUPGRADE) {
            normalizePath(q["path"])
        } else {
            null
        }
        val serviceName = if (transport == Transport.GRPC) {
            val raw = firstOf(q, "servicename") ?: q["path"]?.trim()?.trimStart('/')
            if (!NodeValidator.validServiceName(raw)) fail(ReasonCode.INVALID_PATH)
            raw?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        return finish(
            Node(
                protocol = NodeProtocol.TROJAN,
                host = parts.host,
                port = port,
                credential = password,
                transport = transport,
                security = Security.TLS,
                sni = sni,
                alpn = alpnList(q["alpn"]),
                utlsFingerprint = firstOf(q, "fp", "fingerprint"),
                path = path,
                hostHeader = firstOf(q, "host"),
                serviceName = serviceName,
                insecure = boolFlag(q, "allowinsecure", "insecure", "skip-cert-verify"),
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ shadowsocks

    private fun parseShadowsocks(uri: String): ParseOutcome {
        val afterScheme = uri.substringAfter("://")
        val fragmentSplit = afterScheme.split('#', limit = 2)
        var body = fragmentSplit[0]
        val remark = if (fragmentSplit.size > 1) {
            UriTools.percentDecode(fragmentSplit[1]) ?: fragmentSplit[1]
        } else {
            ""
        }
        var query: Map<String, String> = emptyMap()
        val question = body.indexOf('?')
        if (question >= 0) {
            query = UriTools.parseQuery(body.substring(question + 1))
            body = body.substring(0, question)
        }
        if (query["plugin"] != null) fail(ReasonCode.UNSUPPORTED_PLUGIN, query["plugin"])

        fun fromUserInfo(userInfo: String, host: String, port: Int): ParseOutcome {
            var plain = userInfo
            if (!plain.contains(':')) {
                plain = Base64Codec.decodeText(plain) ?: fail(ReasonCode.INVALID_BASE64, "userinfo")
            } else {
                plain = UriTools.percentDecode(plain) ?: plain
            }
            val method = plain.substringBefore(':').trim().lowercase()
            val password = plain.substringAfter(':', "")
            if (method.isEmpty() || password.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
            if (method !in SS_METHODS) fail(ReasonCode.UNSUPPORTED_CIPHER, method)
            if (method.startsWith("2022-")) {
                // SS2022 keys are Base64 encoded PSKs; validate to avoid guaranteed failures.
                val decoded = Base64Codec.decodeOrNull(password)
                val expected = when (method) {
                    "2022-blake3-aes-128-gcm" -> 16
                    "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305" -> 32
                    else -> 32
                }
                if (decoded == null || decoded.size != expected) {
                    fail(ReasonCode.INVALID_CIPHER, "invalid 2022 psk length")
                }
            }
            return finish(
                Node(
                    protocol = NodeProtocol.SHADOWSOCKS,
                    host = host,
                    port = port,
                    credential = password,
                    security = Security.NONE,
                    cipher = method,
                    remark = remark,
                    rawUri = uri,
                ),
            )
        }

        // Case 1: SIP002 with userinfo@host:port
        val at = body.lastIndexOf('@')
        if (at > 0) {
            val userInfo = body.substring(0, at)
            val hostPort = body.substring(at + 1)
            val splitHostPort = splitHostPort(hostPort) ?: fail(ReasonCode.INVALID_URI, "authority")
            return fromUserInfo(userInfo, splitHostPort.first, splitHostPort.second)
        }

        // Case 2: legacy whole-payload Base64: base64(method:password@host:port)
        val decoded = Base64Codec.decodeText(body) ?: fail(ReasonCode.INVALID_BASE64)
        val innerAt = decoded.lastIndexOf('@')
        if (innerAt <= 0) fail(ReasonCode.INVALID_URI, "legacy ss")
        val credentials = decoded.substring(0, innerAt)
        val hostPort = decoded.substring(innerAt + 1)
        val splitHostPort = splitHostPort(hostPort) ?: fail(ReasonCode.INVALID_URI, "legacy authority")
        return fromUserInfo(credentials, splitHostPort.first, splitHostPort.second)
    }

    private fun splitHostPort(value: String): Pair<String, Int>? {
        val trimmed = value.trim()
        if (trimmed.startsWith("[")) {
            val close = trimmed.indexOf(']')
            if (close < 0) return null
            val host = trimmed.substring(1, close)
            val port = UriTools.parsePort(trimmed.substring(close + 1).removePrefix(":")) ?: return null
            return host to port
        }
        val colon = trimmed.lastIndexOf(':')
        if (colon <= 0) return null
        val host = trimmed.substring(0, colon)
        val port = UriTools.parsePort(trimmed.substring(colon + 1)) ?: return null
        return host to port
    }

    // ------------------------------------------------------------------ hysteria2

    private fun parseHysteria2(uri: String): ParseOutcome {
        val parts = split(uri)
        val password = parts.userInfo.substringAfter(':').ifEmpty { parts.userInfo }
        if (password.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val q = parts.query
        val sni = firstOf(q, "sni", "peer")
        if (!NodeValidator.validSni(sni)) fail(ReasonCode.INVALID_SNI)
        val obfs = firstOf(q, "obfs")?.lowercase()
        val obfsPassword = firstOf(q, "obfs-password", "obfspassword")
        if (obfs != null && obfs.isNotEmpty() && obfs != "salamander") {
            fail(ReasonCode.UNSUPPORTED_SECURITY, "obfs=$obfs")
        }
        if (obfs == "salamander" && obfsPassword.isNullOrEmpty()) {
            fail(ReasonCode.MISSING_CREDENTIAL, "obfs password required")
        }
        return finish(
            Node(
                protocol = NodeProtocol.HYSTERIA2,
                host = parts.host,
                port = port,
                credential = password,
                security = Security.TLS,
                sni = sni,
                alpn = alpnList(q["alpn"]),
                obfsType = obfs?.takeIf { it.isNotEmpty() },
                obfsPassword = obfsPassword,
                insecure = boolFlag(q, "insecure", "allowinsecure"),
                certificatePinSha256 = firstOf(q, "pinsha256"),
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ tuic

    private fun parseTuic(uri: String): ParseOutcome {
        val parts = split(uri)
        val q = parts.query
        if (q["token"] != null) fail(ReasonCode.UNSUPPORTED_TUIC_V4)
        val userInfo = parts.userInfo
        if (userInfo.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        val uuid = userInfo.substringBefore(':')
        val password = userInfo.substringAfter(':', "")
        if (uuid.isEmpty() || password.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        if (!NodeValidator.isUuid(uuid)) fail(ReasonCode.INVALID_UUID)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val sni = firstOf(q, "sni", "peer")
        if (!NodeValidator.validSni(sni)) fail(ReasonCode.INVALID_SNI)
        return finish(
            Node(
                protocol = NodeProtocol.TUIC,
                host = parts.host,
                port = port,
                credential = "$uuid:$password",
                security = Security.TLS,
                sni = sni,
                alpn = alpnList(q["alpn"]),
                insecure = boolFlag(q, "allow_insecure", "insecure", "allowinsecure"),
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ anytls

    private fun parseAnyTls(uri: String): ParseOutcome {
        val parts = split(uri)
        val password = parts.userInfo
        if (password.isEmpty()) fail(ReasonCode.MISSING_CREDENTIAL)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val q = parts.query
        val sni = firstOf(q, "sni", "peer")
        if (!NodeValidator.validSni(sni)) fail(ReasonCode.INVALID_SNI)
        return finish(
            Node(
                protocol = NodeProtocol.ANYTLS,
                host = parts.host,
                port = port,
                credential = password,
                security = Security.TLS,
                sni = sni,
                alpn = alpnList(q["alpn"]),
                utlsFingerprint = firstOf(q, "fp", "fingerprint"),
                insecure = boolFlag(q, "insecure", "allowinsecure"),
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    // ------------------------------------------------------------------ socks / http (opt-in)

    private fun parseSocks(uri: String): ParseOutcome {
        val parts = split(uri)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        val credential = parts.userInfo
        return finish(
            Node(
                protocol = NodeProtocol.SOCKS,
                host = parts.host,
                port = port,
                credential = credential,
                security = Security.NONE,
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }

    private fun parseHttpProxy(uri: String): ParseOutcome {
        val parts = split(uri)
        val port = parts.port ?: fail(ReasonCode.INVALID_PORT)
        return finish(
            Node(
                protocol = NodeProtocol.HTTP,
                host = parts.host,
                port = port,
                credential = parts.userInfo,
                security = if (parts.scheme == "https") Security.TLS else Security.NONE,
                sni = parts.query["sni"],
                remark = parts.fragment,
                rawUri = uri,
            ),
        )
    }
}
