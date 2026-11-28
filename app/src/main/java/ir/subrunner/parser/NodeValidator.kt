package ir.subrunner.parser

import ir.subrunner.domain.ReasonCode
import java.util.Base64

/** Field level validation shared by every protocol parser. */
internal object NodeValidator {

    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val SHORT_ID_REGEX = Regex("^[0-9a-fA-F]{0,16}$")
    private val ALPN_TOKEN = Regex("^[a-z0-9][a-z0-9.\\-]{0,15}$")

    fun isUuid(value: String): Boolean = UUID_REGEX.matches(value)

    fun isRealityPublicKey(value: String): Boolean {
        if (value.isEmpty() || value.length > 64) return false
        val normalized = value.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            0 -> normalized
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> return false
        }
        val bytes = try {
            Base64.getDecoder().decode(padded)
        } catch (e: IllegalArgumentException) {
            return false
        }
        // X25519 public keys are exactly 32 bytes.
        return bytes.size == 32
    }

    fun isRealityShortId(value: String): Boolean = SHORT_ID_REGEX.matches(value)

    fun validAlpn(list: List<String>): List<String>? {
        if (list.isEmpty()) return emptyList()
        for (item in list) {
            if (!ALPN_TOKEN.matches(item.lowercase().trim())) return null
        }
        return list.map { it.lowercase().trim() }
    }

    fun normalizeFlow(raw: String?): String? {
        val value = raw?.trim()?.lowercase() ?: return null
        if (value.isEmpty()) return null
        // The udp443 suffix is deprecated upstream but still appears in feeds.
        val normalized = value.removeSuffix("-udp443")
        return if (normalized == "xtls-rprx-vision") normalized else INVALID_SENTINEL
    }

    fun validPath(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return true
        if (raw.length > 1024) return false
        if (raw.any { it == '\n' || it == '\r' || it.code < 0x20 }) return false
        return true
    }

    fun validServiceName(raw: String?): Boolean {
        if (raw.isNullOrEmpty()) return true
        if (raw.length > 128) return false
        return raw.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '.' || it == '/' }
    }

    fun reasonForHost(host: String): ReasonCode? {
        val normalized = HostValidator.normalize(host) ?: return ReasonCode.INVALID_HOST
        return HostValidator.reasonFor(HostValidator.classify(normalized))
    }

    const val INVALID_SENTINEL = "\u0000invalid"

    fun validSni(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return true
        return HostValidator.normalize(raw) != null
    }
}
