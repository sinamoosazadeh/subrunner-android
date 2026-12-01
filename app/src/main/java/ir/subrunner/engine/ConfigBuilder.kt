package ir.subrunner.engine

import ir.subrunner.domain.Node
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** DNS transport used inside the tunnel. */
enum class DnsServerType(val engineType: String) {
    HTTPS("https"),
    TLS("tls"),
    UDP("udp"),
    LOCAL("local"),
}

data class DnsConfig(
    val type: DnsServerType = DnsServerType.HTTPS,
    /** Host or IP of the resolver. An IP is strongly recommended (avoids a bootstrap loop). */
    val server: String = "1.1.1.1",
    val port: Int? = null,
)

/** IPv6 handling policy for the tunnel. */
enum class Ipv6Policy {
    ENABLED,
    DISABLED,
    PREFER_IPV4,
}

/** How DNS packets leaving apps are captured. */
enum class DnsCaptureMode(val engineValue: String) {
    /** sing-box answers DNS for its own tun addresses (default; works with Android VpnService). */
    HIJACK("hijack"),

    /** DNS is not intercepted; queries are relayed as ordinary traffic. */
    NATIVE("native"),

    /** DNS interception disabled completely. */
    DISABLED("disabled"),
}

data class VpnConfigOptions(
    val mtu: Int = 9000,
    val ipv6Policy: Ipv6Policy = Ipv6Policy.PREFER_IPV4,
    val dns: DnsConfig = DnsConfig(),
    val dnsCapture: DnsCaptureMode = DnsCaptureMode.HIJACK,
    val strictRoute: Boolean = false,
    val autoRoute: Boolean = true,
    val logLevel: String = "warn",
    val includePackages: List<String> = emptyList(),
    val excludePackages: List<String> = emptyList(),
    val stack: String = "gvisor",
    /** URL used by the engine's urltest group to rank candidates. */
    val probeUrl: String = "https://cp.cloudflare.com/generate_204",
    val urltestInterval: String = "3m",
    val urltestTolerance: Int = 100,
)

data class ProbeInbound(
    val port: Int,
    val username: String,
    val password: String,
)

/**
 * Builds the exact JSON documents handed to the production engine.
 *
 * Pure Kotlin on purpose: every generated document can be asserted in JVM unit tests and is
 * additionally validated against the real engine (`Libbox.checkConfig`) before it is used.
 */
object ConfigBuilder {

    const val TUN_IPV4 = "172.19.0.1/30"
    const val AUTO_TAG = "auto"
    const val TUN_IPV6 = "fdfe:dcba:9876::1/126"

    fun vpnConfig(node: Node, options: VpnConfigOptions): String = vpnConfig(listOf(node), options)

    /**
     * TUN configuration for one or more candidates.
     *
     * With two or more candidates the engine's own `urltest` group performs the failover: it
     * measures every candidate and switches automatically when the active one degrades, so
     * failover is engine-native rather than a UI-level retry loop.
     */
    fun vpnConfig(nodes: List<Node>, options: VpnConfigOptions): String {
        require(nodes.isNotEmpty()) { "at least one candidate is required" }
        // Tags are derived from the node fingerprint so that a tag is stable across sessions and
        // identical in the probe and VPN documents; duplicates only need a numeric suffix.
        val used = mutableSetOf<String>()
        val tagged = nodes.map { node ->
            var tag = node.engineTag
            var suffix = 2
            while (!used.add(tag)) {
                tag = "${node.engineTag}-$suffix"
                suffix++
            }
            tag to node
        }
        val finalTag = if (tagged.size == 1) tagged.first().first else AUTO_TAG

        val outbounds = buildJsonArray {
            tagged.forEach { (tag, node) -> add(OutboundMapper.toJson(node, tag)) }
            if (tagged.size > 1) {
                add(
                    buildJsonObject {
                        put("type", "urltest")
                        put("tag", AUTO_TAG)
                        put("outbounds", buildJsonArray { tagged.forEach { (tag, _) -> add(JsonPrimitive(tag)) } })
                        put("url", options.probeUrl)
                        put("interval", options.urltestInterval)
                        put("tolerance", options.urltestTolerance)
                        put("idle_timeout", "30m")
                    },
                )
            }
            add(
                buildJsonObject {
                    put("type", "direct")
                    put("tag", "direct")
                },
            )
        }

        val addresses = buildJsonArray {
            add(JsonPrimitive(TUN_IPV4))
            if (options.ipv6Policy != Ipv6Policy.DISABLED) add(JsonPrimitive(TUN_IPV6))
        }

        val inbound = buildJsonObject {
            put("type", "tun")
            put("tag", "tun-in")
            put("address", addresses)
            put("mtu", options.mtu)
            put("auto_route", options.autoRoute)
            put("strict_route", options.strictRoute)
            put("stack", options.stack)
            put("dns_mode", options.dnsCapture.engineValue)
            if (options.includePackages.isNotEmpty()) {
                put("include_package", buildJsonArray { options.includePackages.forEach { add(JsonPrimitive(it)) } })
            }
            if (options.excludePackages.isNotEmpty()) {
                put("exclude_package", buildJsonArray { options.excludePackages.forEach { add(JsonPrimitive(it)) } })
            }
        }

        val document = buildJsonObject {
            put("log", buildJsonObject {
                put("level", options.logLevel)
                put("timestamp", true)
            })
            put("dns", buildDnsSection(options, finalTag))
            put("inbounds", buildJsonArray { add(inbound) })
            put("outbounds", outbounds)
            put("route", buildJsonObject {
                put("final", finalTag)
                put("auto_detect_interface", true)
                put("default_domain_resolver", buildJsonObject { put("server", "dns-remote") })
            })
            put("experimental", buildJsonObject {
                put("cache_file", buildJsonObject { put("enabled", false) })
            })
        }
        return document.toString()
    }

    private fun buildDnsSection(options: VpnConfigOptions, nodeTag: String): JsonObject {
        val remote = buildJsonObject {
            put("type", options.dns.type.engineType)
            put("tag", "dns-remote")
            put("server", options.dns.server)
            options.dns.port?.let { put("server_port", it) }
            put("detour", nodeTag)
        }
        val local = buildJsonObject {
            put("type", "local")
            put("tag", "dns-local")
        }
        return buildJsonObject {
            put("servers", buildJsonArray {
                add(remote)
                add(local)
            })
            put("final", "dns-remote")
            when (options.ipv6Policy) {
                Ipv6Policy.ENABLED -> put("strategy", "prefer_ipv6")
                Ipv6Policy.DISABLED -> put("strategy", "ipv4_only")
                Ipv6Policy.PREFER_IPV4 -> put("strategy", "prefer_ipv4")
            }
        }
    }

    /**
     * Probe configuration used by the tester process: a loopback-only SOCKS5 inbound with
     * per-session random credentials plus the candidate outbound. No other listener is created.
     */
    fun probeConfig(node: Node, inbound: ProbeInbound): String {
        val nodeTag = node.engineTag
        val document = buildJsonObject {
            put("log", buildJsonObject {
                put("level", "warn")
                put("timestamp", true)
            })
            put("dns", buildJsonObject {
                put("servers", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "local")
                        put("tag", "dns-local")
                    })
                })
                put("final", "dns-local")
            })
            put("inbounds", buildJsonArray {
                add(buildJsonObject {
                    put("type", "socks")
                    put("tag", "probe-in")
                    put("listen", "127.0.0.1")
                    put("listen_port", inbound.port)
                    put("users", buildJsonArray {
                        add(buildJsonObject {
                            put("username", inbound.username)
                            put("password", inbound.password)
                        })
                    })
                })
            })
            put("outbounds", buildJsonArray {
                add(OutboundMapper.toJson(node, nodeTag))
                add(buildJsonObject {
                    put("type", "direct")
                    put("tag", "direct")
                })
            })
            put("route", buildJsonObject {
                put("final", nodeTag)
            })
        }
        return document.toString()
    }

    /** Small helper for diagnostics / the Logs screen. */
    fun summarize(json: String): String {
        val parsed = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(json) as JsonObject }.getOrNull()
            ?: return "invalid json"
        val outbounds: JsonArray = parsed["outbounds"] as? JsonArray ?: JsonArray(emptyList())
        val tags = outbounds.mapNotNull {
            val obj = it as? JsonObject ?: return@mapNotNull null
            (obj["tag"] as? JsonPrimitive)?.content
        }
        return "outbounds=${tags.joinToString(",")}"
    }
}
