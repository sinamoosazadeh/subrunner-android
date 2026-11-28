package ir.subrunner.network

import ir.subrunner.domain.Hashing
import ir.subrunner.domain.ReasonCode

/** Result of applying the URL/canonicalisation policy to a candidate Source URL. */
data class UrlDecision(
    val allowed: Boolean,
    val canonicalUrl: String,
    val host: String,
    val reason: ReasonCode?,
    val requiresConsent: Boolean,
    val note: String = "",
)

/**
 * URL canonicalisation and host security policy (Section 5.5).
 *
 * Default-deny: only well known raw-content hosts are auto-allowed. Anything else needs an
 * explicit one-time per-host consent, and a long list of patterns is hard denied.
 */
object UrlPolicy {

    val ALLOWLIST_HOSTS: Set<String> = setOf(
        "raw.githubusercontent.com",
        "github.com",
        "cdn.jsdelivr.net",
        "fastly.jsdelivr.net",
        "gcore.jsdelivr.net",
        "gitlab.com",
        "codeberg.org",
    )

    /** Hosts whose typosquats are rejected outright (edit distance <= 2). */
    private val LOOKALIKE_TARGETS = listOf("github.com", "githubusercontent.com", "jsdelivr.net")

    private val RELAY_PREFIXES = listOf(
        "gh-proxy", "ghproxy", "ghfast", "ghcontribute", "ghgo", "gh-api", "hubfastgit", "kkgithub",
    )

    private val DENIED_HOST_SUFFIXES = listOf(
        "githubrowcontent.com",
        "githubusercontent.com.cn",
        "githubraw.cn",
    )

    private val DENIED_PATH_PATTERNS = listOf(
        Regex("(?i)^/v2ray/"),
        Regex("(?i).*/sub/[0-9a-fA-F-]{8,}.*"),
        Regex("(?i).*\\.php(\\?.*)?$"),
    )

    private val DENIED_EXACT_HOSTS = setOf(
        "vpn.fail",
        "openproxylist.com",
    )

    private const val MAX_URL_LENGTH = 2048

    fun canonicalize(rawUrl: String): String? {
        val trimmed = rawUrl.trim().trim('\uFEFF', '"', '\'', ' ', '\t', '\r', '\n')
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return null
        var url = trimmed
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "https") return null
        url = url.substring(schemeEnd + 3)

        // Drop fragment (often carries channel names).
        val hash = url.indexOf('#')
        if (hash >= 0) url = url.substring(0, hash)

        val queryIndex = url.indexOf('?')
        var query = ""
        if (queryIndex >= 0) {
            query = url.substring(queryIndex)
            url = url.substring(0, queryIndex)
        }

        var authority = url.substringBefore('/')
        val path = url.removePrefix(authority)
        if (authority.contains('@')) return null // userinfo forbidden
        var host = authority
        var port = ""
        val colon = authority.lastIndexOf(':')
        if (colon > 0) {
            host = authority.substring(0, colon)
            port = authority.substring(colon + 1)
        }
        host = host.lowercase().trimEnd('.')
        if (host.isEmpty()) return null
        if (port.isNotEmpty() && port != "443") return null // non-standard ports forbidden
        if (host.startsWith("[") || host.contains(':')) return null // IPv6 literal
        if (host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return null // IPv4 literal
        if (host.any { it == ' ' || it.code < 0x20 }) return null

        var canonicalPath = path
        // Rewrite recognised GitHub blob/raw paths to raw.githubusercontent.com.
        if (host == "github.com") {
            val rewritten = rewriteGithub(host, canonicalPath)
            if (rewritten != null) {
                val (newHost, newPath) = rewritten
                host = newHost
                canonicalPath = newPath
            }
        }
        canonicalPath = normalizeRefs(canonicalPath)
        if (canonicalPath.isEmpty()) canonicalPath = "/"
        canonicalPath = canonicalPath.replace(Regex("(?i)%2f"), "/")

        return "https://$host$canonicalPath$query"
    }

    private fun rewriteGithub(host: String, path: String): Pair<String, String>? {
        val segments = path.trimStart('/').split('/')
        if (segments.size < 4) return null
        val owner = segments[0]
        val repo = segments[1]
        val kind = segments[2]
        return when {
            kind == "raw" && segments.size >= 4 -> {
                val rest = segments.drop(3).joinToString("/")
                "raw.githubusercontent.com" to "/$owner/$repo/$rest"
            }
            kind == "blob" && segments.size >= 5 -> {
                val rest = segments.drop(4).joinToString("/")
                "raw.githubusercontent.com" to "/$owner/$repo/${segments[3]}/$rest"
            }
            else -> null
        }
    }

    private fun normalizeRefs(path: String): String =
        path.replace(Regex("^(/[^/]+/[^/]+)/refs/heads/"), "$1/")

    fun dedupeKey(canonicalUrl: String): String = Hashing.sha256Hex(canonicalUrl)

    fun decide(rawUrl: String, consentGrantedHosts: Set<String> = emptySet()): UrlDecision {
        val canonical = canonicalize(rawUrl)
            ?: return UrlDecision(false, rawUrl, "", ReasonCode.SOURCE_HTTP_FORBIDDEN, false, "https only, no literals")
        val host = canonical.removePrefix("https://").substringBefore('/').substringBefore(':')
        val path = "/" + canonical.removePrefix("https://").substringAfter('/', "")

        if (isLookalike(host)) {
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_BLOCKED_HOST, false, "lookalike host")
        }
        if (RELAY_PREFIXES.any { host.startsWith(it) }) {
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_BLOCKED_HOST, false, "relay host")
        }
        if (DENIED_HOST_SUFFIXES.any { host.endsWith(it) }) {
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_BLOCKED_HOST, false, "content lookalike")
        }
        if (host in DENIED_EXACT_HOSTS) {
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_BLOCKED_HOST, false, "known relay")
        }
        if (DENIED_PATH_PATTERNS.any { it.matches(path) }) {
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_BLOCKED_HOST, false, "tokenised endpoint")
        }
        if (host == "github.com" && path.contains("/blob/")) {
            // Unrewritable blob page (not a recognised content path) must never be scraped as HTML.
            return UrlDecision(false, canonical, host, ReasonCode.SOURCE_UNSUPPORTED_CONTENT, false, "html page")
        }
        if (host in ALLOWLIST_HOSTS) {
            return UrlDecision(true, canonical, host, null, false, "allowlisted")
        }
        val consent = host in consentGrantedHosts
        return UrlDecision(
            allowed = consent,
            canonicalUrl = canonical,
            host = host,
            reason = if (consent) null else ReasonCode.SOURCE_CONSENT_REQUIRED,
            requiresConsent = !consent,
            note = if (consent) "consented host" else "unknown host needs consent",
        )
    }

    private fun isLookalike(host: String): Boolean = LOOKALIKE_TARGETS.any { target ->
        if (host == target) return@any false
        // Compare against the registrable tail to catch "raw.github.com.evil.tld" style tricks.
        if (host.endsWith(".$target")) return@any true
        distance(host, target) <= 2 && distance(host, target) > 0
    }

    internal fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
