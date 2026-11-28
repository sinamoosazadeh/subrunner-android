package ir.subrunner.parser

import ir.subrunner.domain.Sanitized
import java.net.IDN

/** Classification of a node endpoint host for public-feed safety checks. */
enum class HostClass {
    PUBLIC,
    LOOPBACK,
    PRIVATE,
    LINK_LOCAL,
    CGNAT,
    MULTICAST,
    UNSPECIFIED,
    BENCHMARK,
    INVALID,
}

/**
 * Host name / IP validation and classification.
 *
 * Public subscription feeds occasionally advertise placeholder entries pointing at
 * localhost or RFC1918 space. Those are rejected before they reach the test pipeline.
 */
object HostValidator {

    fun normalize(rawHost: String?): String? {
        val trimmed = rawHost?.trim()?.removeSurrounding("[", "]") ?: return null
        if (trimmed.isEmpty()) return null
        if (!Sanitized.isPlainHost(trimmed)) return null
        val lower = trimmed.lowercase().trimEnd('.')
        if (lower.isEmpty()) return null
        if (lower.contains(':')) {
            // IPv6 literal: keep lowercase canonical text, never resolve names here.
            return if (isValidIpv6Literal(lower)) lower else null
        }
        if (isIpv4(lower)) return lower
        // IDN / DNS name
        val ascii = try {
            IDN.toASCII(lower, IDN.ALLOW_UNASSIGNED).lowercase()
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (ascii.isEmpty() || ascii.length > 253) return null
        val labels = ascii.split('.')
        if (labels.size < 2) return null
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return null
            if (label.startsWith('-') || label.endsWith('-')) return null
            if (!label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) return null
        }
        if (labels.last().all { it.isDigit() }) return null
        return ascii
    }

    fun isIpLiteral(host: String): Boolean = isIpv4(host) || host.contains(':')

    fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return false
            if (!part.all { it.isDigit() }) return false
            if (part.length > 1 && part[0] == '0') return false
            val value = part.toIntOrNull() ?: return false
            if (value > 255) return false
        }
        return true
    }

    fun isValidIpv6Literal(host: String): Boolean {
        if (host.count { it == ':' } < 2) return false
        if (!host.all { it.isDigit() || it in 'a'..'f' || it == ':' || it == '.' }) return false
        val doubleColons = host.split("::").size - 1
        if (doubleColons > 1) return false
        val groups = host.split(':').filter { it.isNotEmpty() }
        for (group in groups) {
            if (group.contains('.')) {
                if (!isIpv4(group)) return false
            } else if (!group.all { it.isDigit() || it in 'a'..'f' } || group.length > 4) {
                return false
            }
        }
        return true
    }

    fun classify(host: String): HostClass {
        if (isIpv4(host)) return classifyIpv4(host)
        if (host.contains(':')) return classifyIpv6(host)
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".localhost")) return HostClass.LOOPBACK
        return HostClass.PUBLIC
    }

    private fun classifyIpv4(host: String): HostClass {
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return HostClass.INVALID
        val a = parts[0]
        val b = parts[1]
        return when {
            a == 0 -> HostClass.UNSPECIFIED
            a == 127 -> HostClass.LOOPBACK
            a == 10 -> HostClass.PRIVATE
            a == 172 && b in 16..31 -> HostClass.PRIVATE
            a == 192 && b == 168 -> HostClass.PRIVATE
            a == 169 && b == 254 -> HostClass.LINK_LOCAL
            a == 100 && b in 64..127 -> HostClass.CGNAT
            a in 224..239 -> HostClass.MULTICAST
            a >= 240 -> HostClass.BENCHMARK
            else -> HostClass.PUBLIC
        }
    }

    private fun classifyIpv6(host: String): HostClass {
        val lower = host.lowercase()
        if (lower == "::" || lower == "::0") return HostClass.UNSPECIFIED
        if (lower == "::1") return HostClass.LOOPBACK
        if (lower.startsWith("fe8") || lower.startsWith("fe9") || lower.startsWith("fea") || lower.startsWith("feb")) {
            return HostClass.LINK_LOCAL
        }
        if (lower.startsWith("fc") || lower.startsWith("fd")) return HostClass.PRIVATE
        if (lower.startsWith("ff")) return HostClass.MULTICAST
        val mapped = lower.removePrefix("::ffff:")
        if (mapped != lower && isIpv4(mapped)) return classifyIpv4(mapped)
        return HostClass.PUBLIC
    }

    fun reasonFor(hostClass: HostClass): ir.subrunner.domain.ReasonCode? = when (hostClass) {
        HostClass.PUBLIC -> null
        HostClass.LOOPBACK -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_LOOPBACK
        HostClass.PRIVATE -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_PRIVATE
        HostClass.LINK_LOCAL -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_LINK_LOCAL
        HostClass.CGNAT -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_CGNAT
        HostClass.MULTICAST -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_MULTICAST
        HostClass.UNSPECIFIED -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_UNSPECIFIED
        HostClass.BENCHMARK -> ir.subrunner.domain.ReasonCode.BLOCKED_HOST_BENCHMARK
        HostClass.INVALID -> ir.subrunner.domain.ReasonCode.INVALID_HOST
    }
}
