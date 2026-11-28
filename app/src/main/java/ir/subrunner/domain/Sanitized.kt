package ir.subrunner.domain

/**
 * Remote feed content is untrusted: strip control characters, bidi overrides/isolates and
 * zero-width tricks before anything reaches the UI, the database or the logs.
 */
object Sanitized {
    private const val MAX_REMARK = 60

    private fun isStripped(c: Char): Boolean = when (c.code) {
        0x0000, 0x0001, 0x0002, 0x0003, 0x0004, 0x0005, 0x0006, 0x0007,
        0x0008, 0x000B, 0x000C, 0x000E, 0x000F, 0x0010, 0x0011, 0x0012,
        0x0013, 0x0014, 0x0015, 0x0016, 0x0017, 0x0018, 0x0019, 0x001A,
        0x001B, 0x001C, 0x001D, 0x001E, 0x001F, 0x007F,
        // bidi embedding/override/isolate controls
        0x202A, 0x202B, 0x202C, 0x202D, 0x202E,
        0x2066, 0x2067, 0x2068, 0x2069,
        // zero width / BOM
        0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0xFEFF, 0x00AD,
        -> true
        else -> false
    }

    fun text(input: String?, maxLength: Int = 512): String {
        if (input.isNullOrEmpty()) return ""
        val builder = StringBuilder(minOf(input.length, maxLength))
        for (c in input) {
            if (isStripped(c)) continue
            if (c == '\n' || c == '\r' || c == '\t') {
                builder.append(' ')
                continue
            }
            builder.append(c)
            if (builder.length >= maxLength) break
        }
        return builder.toString().trim()
    }

    fun remark(input: String?): String = text(input, MAX_REMARK)

    fun host(input: String?): String = text(input, 253).lowercase()

    /** Hostnames must be plain ASCII after IDNA conversion, no controls, no whitespace. */
    fun isPlainHost(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        for (c in host) {
            val ok = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-' || c == '_' || c == ':'
            if (!ok) return false
        }
        return true
    }
}
