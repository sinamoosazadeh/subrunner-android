package ir.subrunner.parser

import ir.subrunner.domain.Node
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.domain.Sanitized

/**
 * Final safety gate applied to *every* Node, regardless of which format it came from
 * (URI list, Clash YAML, sing-box JSON, user import).
 */
object NodeSanity {

    fun check(node: Node): ParseOutcome {
        val host = HostValidator.normalize(node.host)
            ?: return ParseOutcome.Rejected(ReasonCode.INVALID_HOST, "unparsable host")
        HostValidator.reasonFor(HostValidator.classify(host))?.let {
            return ParseOutcome.Rejected(it, host)
        }
        if (node.port !in 1..65535) return ParseOutcome.Rejected(ReasonCode.INVALID_PORT)
        val warnings = mutableListOf<ReasonCode>()
        if (node.insecure) warnings += ReasonCode.WARN_INSECURE_TLS
        if (node.certificatePinSha256 != null) warnings += ReasonCode.WARN_CERTIFICATE_PIN
        if (node.protocol.isQuic) warnings += ReasonCode.WARN_UDP_UNPROBED
        val clean = node.copy(
            host = host,
            remark = Sanitized.remark(node.remark),
            sni = node.sni?.let { Sanitized.text(it, 253).lowercase() }?.takeIf { it.isNotBlank() },
            hostHeader = node.hostHeader?.let { Sanitized.text(it, 253) }?.takeIf { it.isNotBlank() },
        )
        return ParseOutcome.Accepted(clean, warnings.distinct())
    }
}
