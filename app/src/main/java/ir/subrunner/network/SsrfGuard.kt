package ir.subrunner.network

import ir.subrunner.domain.ReasonCode
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Server-side request forgery guard for catalog fetching.
 *
 * Every hop (initial request and each redirect) is resolved and classified. Non-public targets
 * are refused, and the same validated address list is fed back to the HTTP client so a DNS
 * rebinding answer cannot swap the destination between validation and connection.
 */
object SsrfGuard {

    fun classify(address: InetAddress): ReasonCode? {
        if (address.isAnyLocalAddress) return ReasonCode.SOURCE_BLOCKED_HOST
        if (address.isLoopbackAddress) return ReasonCode.BLOCKED_HOST_LOOPBACK
        if (address.isLinkLocalAddress) return ReasonCode.BLOCKED_HOST_LINK_LOCAL
        if (address.isMulticastAddress) return ReasonCode.BLOCKED_HOST_MULTICAST
        if (address.isSiteLocalAddress) return ReasonCode.BLOCKED_HOST_PRIVATE
        val bytes = address.address
        if (bytes.size == 4) {
            val first = bytes[0].toInt() and 0xff
            val second = bytes[1].toInt() and 0xff
            if (first == 0) return ReasonCode.BLOCKED_HOST_UNSPECIFIED
            if (first == 127) return ReasonCode.BLOCKED_HOST_LOOPBACK
            if (first == 169 && second == 254) return ReasonCode.BLOCKED_HOST_LINK_LOCAL
            if (first == 100 && second in 64..127) return ReasonCode.BLOCKED_HOST_CGNAT
            if (first >= 224) return ReasonCode.BLOCKED_HOST_MULTICAST
        } else if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            if (first == 0xfd || first == 0xfc) return ReasonCode.BLOCKED_HOST_PRIVATE
            if (first == 0xfe && (bytes[1].toInt() and 0xc0) == 0x80) return ReasonCode.BLOCKED_HOST_LINK_LOCAL
            if (first == 0xff) return ReasonCode.BLOCKED_HOST_MULTICAST
            if (address.isLoopbackAddress) return ReasonCode.BLOCKED_HOST_LOOPBACK
            // IPv4-mapped ::ffff:a.b.c.d
            if (bytes.take(10).all { it == 0.toByte() } && bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()) {
                val mapped = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                return classify(mapped)
            }
        }
        return null
    }

    fun check(addresses: List<InetAddress>): ReasonCode? {
        if (addresses.isEmpty()) return ReasonCode.SOURCE_FETCH_FAILED
        for (address in addresses) {
            classify(address)?.let { return it }
        }
        return null
    }

    /** Resolves a host and validates every returned address. */
    fun resolve(host: String): Result<List<InetAddress>> {
        val addresses = try {
            InetAddress.getAllByName(host).toList()
        } catch (e: UnknownHostException) {
            return Result.failure(e)
        }
        val reason = check(addresses)
        if (reason != null) return Result.failure(BlockedHostException(reason, host))
        return Result.success(addresses)
    }

    class BlockedHostException(val reason: ReasonCode, val host: String) :
        Exception("blocked host $host ($reason)")
}
