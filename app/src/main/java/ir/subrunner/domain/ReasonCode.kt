package ir.subrunner.domain

/**
 * Stable rejection/acceptance reason codes. These values are persisted and shown to the user,
 * so they must never be renamed silently.
 */
enum class ReasonCode {
    // --- syntax ---
    INVALID_URI,
    EMPTY_INPUT,
    INVALID_BASE64,
    INVALID_PORT,
    MISSING_HOST,
    INVALID_HOST,
    MISSING_CREDENTIAL,
    INVALID_UUID,
    INVALID_CIPHER,
    INVALID_PATH,
    INVALID_ALPN,
    INVALID_FLOW,
    INVALID_REALITY_KEY,
    INVALID_REALITY_SHORT_ID,
    INVALID_SNI,
    INVALID_QUERY,

    // --- unsupported ---
    UNSUPPORTED_SCHEME,
    UNSUPPORTED_PROTOCOL,
    UNSUPPORTED_TRANSPORT,
    UNSUPPORTED_SECURITY,
    UNSUPPORTED_CIPHER,
    UNSUPPORTED_PLUGIN,
    UNSUPPORTED_XHTTP,
    UNSUPPORTED_SSR,
    UNSUPPORTED_JUICITY,
    UNSUPPORTED_SNELL,
    UNSUPPORTED_MIERU,
    UNSUPPORTED_MTPROTO,
    UNSUPPORTED_TUIC_V4,
    UNSUPPORTED_NAIVE,
    UNSUPPORTED_WIREGUARD,
    UNSUPPORTED_HYSTERIA_V1,
    UNSUPPORTED_FORMAT,
    OPT_IN_PROTOCOL_DISABLED,

    // --- blocked endpoints ---
    BLOCKED_HOST_LOOPBACK,
    BLOCKED_HOST_PRIVATE,
    BLOCKED_HOST_LINK_LOCAL,
    BLOCKED_HOST_CGNAT,
    BLOCKED_HOST_MULTICAST,
    BLOCKED_HOST_UNSPECIFIED,
    BLOCKED_HOST_BENCHMARK,

    // --- warnings (node still accepted) ---
    WARN_INSECURE_TLS,
    WARN_CERTIFICATE_PIN,
    WARN_UNKNOWN_PARAMETER,
    WARN_UDP_UNPROBED,

    // --- import pipeline ---
    DUPLICATE_NODE,
    SOURCE_EMPTY,
    SOURCE_TOO_LARGE,
    SOURCE_BLOCKED_HOST,
    SOURCE_HTTP_FORBIDDEN,
    SOURCE_CONSENT_REQUIRED,
    SOURCE_FETCH_FAILED,
    SOURCE_UNSUPPORTED_CONTENT,
    RUN_CANCELLED,
    ;

    val isWarning: Boolean get() = name.startsWith("WARN_")
}

/** Result of parsing one candidate configuration. */
sealed interface ParseOutcome {
    data class Accepted(val node: Node, val warnings: List<ReasonCode> = emptyList()) : ParseOutcome

    data class Rejected(val reason: ReasonCode, val detail: String = "") : ParseOutcome
}

/** Test-time failure codes (Section 9.9 of the specification). */
enum class FailCode {
    INVALID_URI,
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_PROTOCOL,
    BLOCKED_HOST,
    DNS_FAIL,
    TCP_TIMEOUT,
    TLS_FAIL,
    REALITY_FAIL,
    HANDSHAKE_TIMEOUT,
    PROBE_BAD_STATUS,
    PROBE_CAPTIVE,
    ENGINE_REJECTED_CONFIG,
    ENGINE_CRASH,
    CANCELLED,
    UDP_UNPROBED,
    NO_INTERNET,
    VPN_CONFLICT,
    TIMEOUT,
    UNKNOWN,
}

/** Node lifecycle status. */
enum class NodeStatus {
    NEW,
    PASSED,
    FAILED,
    UNSUPPORTED,
    BLOCKED,
    STALE,
}

/** Network class a test was performed on. */
enum class NetworkClass {
    WIFI,
    CELL,
    OTHER,
}
