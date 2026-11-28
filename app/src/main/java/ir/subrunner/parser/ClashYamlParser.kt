package ir.subrunner.parser

import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor

/**
 * Clash / Clash.Meta YAML importer.
 *
 * The YAML parser runs with hard resource limits (alias count, nesting depth, code points) so
 * alias bombs and deeply nested documents are rejected instead of consuming the process.
 */
object ClashYamlParser {

    data class Result(
        val nodes: List<ParseOutcome>,
        val rejected: List<ReasonCode>,
        val documentError: ReasonCode? = null,
    )

    fun parse(text: String, maxProxies: Int = 5000): Result {
        val options = LoaderOptions().apply {
            maxAliasesForCollections = 20
            nestingDepthLimit = 20
            codePointLimit = 8 * 1024 * 1024
            isAllowDuplicateKeys = false
        }
        val root = try {
            Yaml(SafeConstructor(options)).load<Any?>(text)
        } catch (e: Exception) {
            val message = (e.message ?: "").lowercase()
            val reason = when {
                message.contains("alias") -> ReasonCode.INVALID_URI
                message.contains("nesting") || message.contains("depth") -> ReasonCode.INVALID_URI
                else -> ReasonCode.UNSUPPORTED_FORMAT
            }
            return Result(emptyList(), emptyList(), reason)
        }
        val map = root as? Map<*, *> ?: return Result(emptyList(), emptyList(), ReasonCode.UNSUPPORTED_FORMAT)
        val proxies = map["proxies"] as? List<*> ?: return Result(emptyList(), emptyList(), ReasonCode.SOURCE_EMPTY)

        val nodes = ArrayList<ParseOutcome>(minOf(proxies.size, maxProxies))
        val rejected = ArrayList<ReasonCode>()
        for ((index, raw) in proxies.withIndex()) {
            if (index >= maxProxies) break
            val proxy = raw as? Map<*, *> ?: continue
            val outcome = parseProxy(proxy)
            if (outcome is ParseOutcome.Rejected) rejected += outcome.reason
            nodes += outcome
        }
        return Result(nodes, rejected)
    }

    private fun str(map: Map<*, *>, vararg keys: String): String? {
        for (key in keys) {
            val value = map[key] ?: continue
            val text = value.toString().trim()
            if (text.isNotEmpty() && text != "null") return text
        }
        return null
    }

    private fun boolValue(map: Map<*, *>, vararg keys: String): Boolean {
        for (key in keys) {
            when (val value = map[key]) {
                is Boolean -> if (value) return true
                is String -> if (value.equals("true", true) || value == "1") return true
                is Number -> if (value.toInt() == 1) return true
            }
        }
        return false
    }

    private fun intValue(map: Map<*, *>, vararg keys: String): Int? {
        for (key in keys) {
            when (val value = map[key]) {
                is Number -> return value.toInt()
                is String -> value.trim().toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun parseProxy(proxy: Map<*, *>): ParseOutcome {
        val type = str(proxy, "type")?.lowercase() ?: return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL)
        val protocol = when (type) {
            "vless" -> NodeProtocol.VLESS
            "vmess" -> NodeProtocol.VMESS
            "trojan" -> NodeProtocol.TROJAN
            "ss", "shadowsocks" -> NodeProtocol.SHADOWSOCKS
            "hysteria2", "hy2" -> NodeProtocol.HYSTERIA2
            "tuic" -> NodeProtocol.TUIC
            "anytls" -> NodeProtocol.ANYTLS
            "socks5", "socks" -> return ParseOutcome.Rejected(ReasonCode.OPT_IN_PROTOCOL_DISABLED, "socks")
            "http", "https" -> return ParseOutcome.Rejected(ReasonCode.OPT_IN_PROTOCOL_DISABLED, "http")
            "ssr" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SSR)
            "snell" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_SNELL)
            "mieru" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_MIERU)
            "juicity" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_JUICITY)
            "wireguard" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_WIREGUARD)
            "hysteria" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_HYSTERIA_V1)
            "anytls-v2" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL, type)
            else -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PROTOCOL, type)
        }

        val server = str(proxy, "server") ?: return ParseOutcome.Rejected(ReasonCode.MISSING_HOST)
        val port = intValue(proxy, "port") ?: return ParseOutcome.Rejected(ReasonCode.INVALID_PORT)

        val networkRaw = str(proxy, "network")?.lowercase()
        val transport = when (networkRaw) {
            null, "", "tcp" -> Transport.TCP
            "ws" -> Transport.WS
            "grpc" -> Transport.GRPC
            "h2", "http" -> Transport.HTTP
            "httpupgrade" -> Transport.HTTPUPGRADE
            "xhttp", "splithttp" -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_XHTTP)
            else -> return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_TRANSPORT, networkRaw)
        }

        val wsOpts = proxy["ws-opts"] as? Map<*, *>
        val grpcOpts = proxy["grpc-opts"] as? Map<*, *>
        val realityOpts = proxy["reality-opts"] as? Map<*, *>
        val headers = wsOpts?.get("headers") as? Map<*, *>

        val tlsEnabled = boolValue(proxy, "tls", "reality")
        val security = when {
            realityOpts != null -> Security.REALITY
            tlsEnabled -> Security.TLS
            protocol == NodeProtocol.TROJAN || protocol == NodeProtocol.HYSTERIA2 ||
                protocol == NodeProtocol.TUIC || protocol == NodeProtocol.ANYTLS -> Security.TLS
            else -> Security.NONE
        }

        if (protocol == NodeProtocol.SHADOWSOCKS && str(proxy, "plugin") != null) {
            return ParseOutcome.Rejected(ReasonCode.UNSUPPORTED_PLUGIN, str(proxy, "plugin") ?: "")
        }

        val credential = when (protocol) {
            NodeProtocol.VLESS, NodeProtocol.VMESS -> str(proxy, "uuid") ?: ""
            NodeProtocol.TUIC -> {
                val uuid = str(proxy, "uuid") ?: ""
                val password = str(proxy, "password") ?: ""
                if (uuid.isEmpty() || password.isEmpty()) "" else "$uuid:$password"
            }
            else -> str(proxy, "password") ?: ""
        }
        if (credential.isEmpty()) return ParseOutcome.Rejected(ReasonCode.MISSING_CREDENTIAL)

        val alpn = when (val raw = proxy["alpn"]) {
            is List<*> -> raw.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
            is String -> raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            else -> emptyList()
        }

        val obfs = str(proxy, "obfs")?.lowercase()
        val obfsPassword = str(proxy, "obfs-password")

        val node = Node(
            protocol = protocol,
            host = server,
            port = port,
            credential = credential,
            transport = transport,
            security = security,
            sni = str(proxy, "servername", "sni", "peer"),
            alpn = alpn,
            utlsFingerprint = str(proxy, "client-fingerprint", "fingerprint"),
            realityPublicKey = realityOpts?.get("public-key")?.toString(),
            realityShortId = realityOpts?.get("short-id")?.toString(),
            flow = str(proxy, "flow"),
            path = (wsOpts?.get("path")?.toString() ?: str(proxy, "ws-path"))?.takeIf { it.isNotBlank() }
                ?.let { if (it.startsWith("/")) it else "/$it" },
            hostHeader = headers?.get("Host")?.toString() ?: headers?.get("host")?.toString(),
            serviceName = grpcOpts?.get("grpc-service-name")?.toString(),
            cipher = str(proxy, "cipher", "method") ?: if (protocol == NodeProtocol.VMESS) "auto" else null,
            alterId = intValue(proxy, "alterId", "alter-id") ?: 0,
            obfsType = obfs,
            obfsPassword = obfsPassword,
            insecure = boolValue(proxy, "skip-cert-verify", "allow-insecure"),
            remark = str(proxy, "name") ?: "",
            rawUri = "",
        )
        return NodeSanity.check(node)
    }
}
