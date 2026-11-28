package ir.subrunner.parser

/**
 * Tolerant Base64 decoder for subscription payloads.
 *
 * Handles the standard and URL-safe alphabets, missing padding, embedded whitespace/CRLF,
 * a leading UTF-8 BOM and a *bounded* number of nested encodings. Nested decoding is capped so
 * a hostile feed cannot turn into an amplification bomb.
 */
object Base64Codec {
    private const val MAX_NESTING = 2

    private fun normalize(input: String): String {
        val builder = StringBuilder(input.length)
        for (c in input) {
            when {
                c.isWhitespace() -> {}
                c == '\uFEFF' -> {}
                c == '-' -> builder.append('+')
                c == '_' -> builder.append('/')
                else -> builder.append(c)
            }
        }
        return builder.toString()
    }

    fun decodeOrNull(input: String): ByteArray? {
        val cleaned = normalize(input)
        if (cleaned.isEmpty()) return null
        if (cleaned.any { !(it.isLetterOrDigit() || it == '+' || it == '/' || it == '=') }) return null
        val padding = when (cleaned.length % 4) {
            0 -> 0
            2 -> 2
            3 -> 1
            else -> return null
        }
        val padded = cleaned + "=".repeat(padding)
        // Reject the canonical-biased "-_" leftover case early to avoid silent corruption.
        if (padded.contains('=') && padded.indexOf('=') < padded.length - 2) {
            val tail = padded.substring(padded.indexOf('='))
            if (tail.any { it != '=' }) return null
        }
        return try {
            java.util.Base64.getDecoder().decode(padded)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun decodeText(input: String): String? = decodeOrNull(input)?.toString(Charsets.UTF_8)

    /**
     * Decodes [input] as Base64, repeating while the decoded text still looks like Base64 and
     * contains no proxy URI scheme. Depth is limited to [MAX_NESTING].
     */
    fun decodeNested(input: String, maxBytes: Int): String? {
        var current = input
        var depth = 0
        var best: String? = null
        while (depth <= MAX_NESTING) {
            val bytes = decodeOrNull(current) ?: break
            if (bytes.size > maxBytes) return null
            val text = bytes.toString(Charsets.UTF_8)
            if (text.isEmpty()) break
            val printableRatio = text.count { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 || it.code > 160 }
                .toDouble() / text.length
            if (printableRatio < 0.9) break
            best = text
            if (looksLikeProxyUri(text)) break
            current = text.trim()
            depth++
        }
        return best
    }

    fun looksLikeProxyUri(text: String): Boolean {
        val probe = text.take(4096).lowercase()
        return KNOWN_SCHEMES.any { probe.contains("$it://") }
    }

    private val KNOWN_SCHEMES = listOf(
        "vless", "vmess", "trojan", "ss", "hysteria2", "hy2", "tuic", "anytls", "socks", "ssr", "wireguard", "hysteria",
    )

    fun encode(bytes: ByteArray): String = java.util.Base64.getEncoder().encodeToString(bytes)
}
