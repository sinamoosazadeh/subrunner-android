package ir.subrunner.parser

internal data class SplitUri(
    val scheme: String,
    val userInfo: String,
    val host: String,
    val port: Int?,
    val path: String,
    val query: Map<String, String>,
    val fragment: String,
)

/** Hand-rolled URI splitter (java.net.URI rejects too many real-world subscription links). */
internal object UriTools {

    fun percentDecode(value: String): String? {
        if (!value.contains('%')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%') {
                if (i + 2 >= value.length) return null
                val hex = value.substring(i + 1, i + 3)
                val code = hex.toIntOrNull(16) ?: return null
                out.append(code.toChar())
                i += 3
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    fun parseQuery(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (pair in raw.split('&', ';')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
            val rawValue = if (eq >= 0) pair.substring(eq + 1) else ""
            val key = percentDecode(rawKey)?.trim()?.lowercase() ?: continue
            val value = percentDecode(rawValue)?.trim() ?: continue
            if (key.isEmpty()) continue
            // Duplicate keys: first occurrence wins, later ones are ignored deterministically.
            if (!result.containsKey(key)) result[key] = value
        }
        return result
    }

    fun split(rawUri: String): SplitUri? {
        val uri = rawUri.trim().trim('\uFEFF', ' ', '\t', '\r', '\n')
        val schemeEnd = uri.indexOf("://")
        if (schemeEnd <= 0 || schemeEnd > 16) return null
        val scheme = uri.substring(0, schemeEnd).lowercase()
        if (!scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }) return null
        var rest = uri.substring(schemeEnd + 3)

        var fragment = ""
        val hash = rest.indexOf('#')
        if (hash >= 0) {
            fragment = percentDecode(rest.substring(hash + 1))?.let { ir.subrunner.domain.Sanitized.text(it) } ?: ""
            rest = rest.substring(0, hash)
        }

        var query: Map<String, String> = emptyMap()
        val lastAt = rest.lastIndexOf('@')
        val querySearchFrom = if (lastAt >= 0) lastAt else 0
        val questionMark = rest.indexOf('?', querySearchFrom)
        if (questionMark >= 0) {
            query = parseQuery(rest.substring(questionMark + 1))
            rest = rest.substring(0, questionMark)
        }

        var path = ""
        val at = rest.lastIndexOf('@')
        val pathSearchFrom = if (at >= 0) at else 0
        val slash = rest.indexOf('/', pathSearchFrom)
        if (slash >= 0) {
            path = percentDecode(rest.substring(slash)) ?: rest.substring(slash)
            rest = rest.substring(0, slash)
        }

        var authority = rest
        var userInfo = ""
        val atSign = authority.lastIndexOf('@')
        if (atSign >= 0) {
            userInfo = percentDecode(authority.substring(0, atSign)) ?: return null
            authority = authority.substring(atSign + 1)
        }

        var host: String
        var port: Int? = null
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close < 0) return null
            host = authority.substring(1, close)
            val remainder = authority.substring(close + 1)
            if (remainder.startsWith(":")) {
                port = remainder.substring(1).takeIf { it.isNotEmpty() }?.toIntOrNull() ?: return null
            } else if (remainder.isNotEmpty()) {
                return null
            }
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon >= 0 && authority.indexOf(':') == colon) {
                host = authority.substring(0, colon)
                val portText = authority.substring(colon + 1)
                if (portText.isNotEmpty()) {
                    port = portText.toIntOrNull() ?: return null
                }
            } else if (colon >= 0) {
                // Bare IPv6 literal without brackets, no port.
                host = authority
            } else {
                host = authority
            }
        }
        if (host.isEmpty()) return null
        return SplitUri(scheme, userInfo, host, port, path, query, fragment)
    }

    fun parsePort(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim().toIntOrNull() ?: return null
        return if (value in 1..65535) value else null
    }

    /** Hysteria2 style ports allow lists and ranges: "443", "443,8443", "443-8443". */
    fun parseFirstPort(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val first = raw.split(',').firstOrNull()?.trim() ?: return null
        if (first.contains('-')) {
            val start = first.substringBefore('-').trim().toIntOrNull() ?: return null
            return if (start in 1..65535) start else null
        }
        return parsePort(first)
    }
}
