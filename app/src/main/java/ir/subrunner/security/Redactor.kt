package ir.subrunner.security

/**
 * Redaction of secrets before anything reaches logs, crash reports or exported text.
 *
 * Proxy credentials (UUIDs, passwords, Reality public keys, subscription tokens) must never be
 * written in clear text. Redaction is ON by default and only the explicit "export logs with
 * consent" flow may bypass it, and even then credentials stay masked.
 */
object Redactor {

    private val UUID_REGEX = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val LONG_HEX = Regex("\\b[0-9a-fA-F]{16,}\\b")
    private val LONG_B64 = Regex("\\b[A-Za-z0-9+/_-]{24,}={0,2}")
    private val URI_REGEX = Regex("(vless|vmess|trojan|ss|hysteria2|hy2|tuic|anytls|socks5?|http)://[^\\s\"']+")
    private val KV_SECRET = Regex(
        "(?i)(password|passwd|pass|uuid|pbk|public[_-]?key|short[_-]?id|sid|token|secret|auth|key)\\s*[=:]\\s*[^\\s,;&\"']+",
    )
    private val IPV4_REGEX = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")

    fun redactUri(uri: String): String {
        val scheme = uri.substringBefore("://", "")
        if (scheme.isEmpty()) return "<redacted>"
        return "$scheme://<redacted>"
    }

    fun redact(text: String, maskHosts: Boolean = true): String {
        if (text.isEmpty()) return text
        var output = text.replace(URI_REGEX) { match -> redactUri(match.value) }
        output = output.replace(UUID_REGEX, "<uuid>")
        output = output.replace(KV_SECRET) { match ->
            val key = match.value.substringBefore('=').substringBefore(':').trim()
            "$key=<redacted>"
        }
        output = output.replace(LONG_HEX, "<hex>")
        output = output.replace(LONG_B64, "<b64>")
        if (maskHosts) {
            output = output.replace(IPV4_REGEX) { match ->
                val parts = match.value.split('.')
                if (parts.size == 4) "${parts[0]}.${parts[1]}.x.x" else "x.x.x.x"
            }
        }
        return output
    }

    /** Masks the middle of a host so support screenshots do not leak the server address. */
    fun maskHost(host: String): String {
        if (host.isEmpty()) return host
        if (host.contains(':')) return "ipv6-xxxx"
        val parts = host.split('.')
        if (parts.size >= 3) {
            return parts.mapIndexed { index, part ->
                if (index == 0 && part.isNotEmpty()) "${part.take(2)}***" else "***"
            }.joinToString(".")
        }
        return if (host.length <= 4) "****" else "${host.take(2)}***${host.takeLast(1)}"
    }
}
