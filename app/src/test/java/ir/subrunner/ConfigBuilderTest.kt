package ir.subrunner

import ir.subrunner.domain.Node
import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import ir.subrunner.engine.ConfigBuilder
import ir.subrunner.engine.ProbeInbound
import ir.subrunner.engine.VpnConfigOptions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBuilderTest {

    private fun node(host: String = "example.com", port: Int = 443): Node = Node(
        protocol = NodeProtocol.VLESS,
        host = host,
        port = port,
        credential = "11111111-2222-3333-4444-555555555555",
        transport = Transport.WS,
        security = Security.TLS,
        sni = "example.com",
        path = "/ws",
        utlsFingerprint = "chrome",
        rawUri = "vless://test",
    )

    @Test
    fun probeConfigListensOnlyOnLoopback() {
        val json = Json.parseToJsonElement(
            ConfigBuilder.probeConfig(node(), ProbeInbound(31234, "user1", "pass1")),
        ).jsonObject
        val inbound = json["inbounds"]!!.jsonArray.single().jsonObject
        assertEquals("socks", inbound["type"]!!.jsonPrimitive.content)
        assertEquals("127.0.0.1", inbound["listen"]!!.jsonPrimitive.content)
        assertEquals(31234, inbound["listen_port"]!!.jsonPrimitive.content.toInt())
        val route = json["route"]!!.jsonObject
        assertEquals(node().engineTag, route["final"]!!.jsonPrimitive.content)
    }

    @Test
    fun vpnConfigUsesTunInboundAndNoLoopbackListener() {
        val text = ConfigBuilder.vpnConfig(node(), VpnConfigOptions())
        val json = Json.parseToJsonElement(text).jsonObject
        val inbound = json["inbounds"]!!.jsonArray.single().jsonObject
        assertEquals("tun", inbound["type"]!!.jsonPrimitive.content)
        assertFalse(text.contains("\"listen\""))
        assertFalse(text.contains("127.0.0.1"))
        assertEquals("hijack", inbound["dns_mode"]!!.jsonPrimitive.content)
    }

    @Test
    fun multipleCandidatesProduceUrltestGroup() {
        val json = Json.parseToJsonElement(
            ConfigBuilder.vpnConfig(listOf(node("a.example"), node("b.example")), VpnConfigOptions()),
        ).jsonObject
        val outbounds = json["outbounds"]!!.jsonArray.map { it.jsonObject }
        val urltest = outbounds.first { it["type"]!!.jsonPrimitive.content == "urltest" }
        assertEquals(2, urltest["outbounds"]!!.jsonArray.size)
        assertEquals("auto", json["route"]!!.jsonObject["final"]!!.jsonPrimitive.content)
    }

    @Test
    fun singleCandidateHasNoUrltest() {
        val json = Json.parseToJsonElement(
            ConfigBuilder.vpnConfig(node(), VpnConfigOptions()),
        ).jsonObject
        val types = json["outbounds"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content }
        assertFalse(types.contains("urltest"))
        assertEquals(node().engineTag, json["route"]!!.jsonObject["final"]!!.jsonPrimitive.content)
    }

    @Test
    fun dnsSectionPinsRemoteResolverToTheTunnel() {
        val json: JsonObject = Json.parseToJsonElement(
            ConfigBuilder.vpnConfig(node(), VpnConfigOptions()),
        ).jsonObject
        val servers = json["dns"]!!.jsonObject["servers"]!!.jsonArray.map { it.jsonObject }
        val remote = servers.first { it["tag"]!!.jsonPrimitive.content == "dns-remote" }
        assertEquals(node().engineTag, remote["detour"]!!.jsonPrimitive.content)
        assertTrue(servers.any { it["type"]!!.jsonPrimitive.content == "local" })
    }
}
