package ir.subrunner.parser

/** Detected structure of a fetched source payload. */
enum class FeedFormat {
    URI_LIST,
    B64_LIST,
    CLASH_YAML,
    SINGBOX_JSON,
    XRAY_JSON,
    META_MARKDOWN,
    HTML,
    UNKNOWN,
}

/**
 * Content sniffing. Content-Type headers are advisory only: the bytes decide.
 */
object ContentSniffer {

    fun sniff(bytes: ByteArray, contentType: String? = null): FeedFormat {
        if (bytes.isEmpty()) return FeedFormat.UNKNOWN
        val head = bytes.copyOfRange(0, minOf(bytes.size, 64 * 1024)).toString(Charsets.UTF_8)
        val trimmed = head.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty()) return FeedFormat.UNKNOWN
        val lower = trimmed.lowercase()

        if (lower.startsWith("<!doctype html") || lower.startsWith("<html") || lower.startsWith("<?xml") ||
            lower.contains("<body") && lower.contains("</html>")
        ) {
            return FeedFormat.HTML
        }

        if (lower.startsWith("{") || lower.startsWith("[")) {
            return sniffJson(trimmed)
        }

        if (looksLikeClash(lower)) return FeedFormat.CLASH_YAML

        if (Base64Codec.looksLikeProxyUri(trimmed)) {
            // Not plain Base64: it already contains URIs.
            return if (looksLikeMarkdown(trimmed)) FeedFormat.META_MARKDOWN else FeedFormat.URI_LIST
        }

        val decoded = Base64Codec.decodeNested(trimmed, maxBytes = 8 * 1024 * 1024)
        if (decoded != null && Base64Codec.looksLikeProxyUri(decoded)) {
            return if (looksLikeClash(decoded.lowercase())) FeedFormat.CLASH_YAML else FeedFormat.B64_LIST
        }

        if (looksLikeMarkdown(trimmed)) return FeedFormat.META_MARKDOWN
        if (trimmed.contains("://")) return FeedFormat.URI_LIST
        if (looksLikeBase64Body(trimmed)) return FeedFormat.B64_LIST
        return FeedFormat.UNKNOWN
    }

    private fun sniffJson(text: String): FeedFormat {
        val lower = text.take(200_000).lowercase()
        return when {
            lower.contains("\"outbounds\"") && lower.contains("\"type\"") -> {
                if (lower.contains("\"protocol\"") && lower.contains("\"settings\"")) FeedFormat.XRAY_JSON else FeedFormat.SINGBOX_JSON
            }
            lower.contains("\"proxies\"") -> FeedFormat.SINGBOX_JSON
            else -> FeedFormat.UNKNOWN
        }
    }

    private fun looksLikeClash(lower: String): Boolean {
        val hasProxies = lower.contains("proxies:") || lower.contains("\"proxies\"")
        val hasClashOnly = lower.contains("proxy-groups:") || lower.contains("mixed-port:") ||
            lower.contains("rule-providers:") || lower.contains("proxy-providers:") ||
            lower.contains("allow-lan:")
        return hasProxies && hasClashOnly
    }

    private fun looksLikeMarkdown(text: String): Boolean {
        val lines = text.lineSequence().take(200).toList()
        val headingCount = lines.count { it.trimStart().startsWith("#") }
        val linkCount = lines.count { it.contains("](") }
        val fenceCount = lines.count { it.trimStart().startsWith("```") }
        val uriCount = lines.count { it.contains("://") }
        return (headingCount >= 2 && linkCount >= 2) || (fenceCount >= 2 && uriCount > 0) ||
            (linkCount >= 5 && uriCount >= 5)
    }

    private fun looksLikeBase64Body(text: String): Boolean {
        val sample = text.take(4096).filterNot { it.isWhitespace() }
        if (sample.length < 32) return false
        return sample.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '-' || it == '_' }
    }
}
