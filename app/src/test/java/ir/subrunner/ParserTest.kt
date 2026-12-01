package ir.subrunner

import ir.subrunner.domain.NodeProtocol
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.domain.ReasonCode
import ir.subrunner.domain.Security
import ir.subrunner.domain.Transport
import ir.subrunner.parser.NodeUriParser
import ir.subrunner.parser.SingBoxJsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {

    private fun accepted(uri: String) = NodeUriParser.parse(uri, allowOptInProtocols = false) as? ParseOutcome.Accepted

    private fun reason(uri: String) = (NodeUriParser.parse(uri, allowOptInProtocols = false) as? ParseOutcome.Rejected)?.reason

    @Test
    fun vlessRealityUriIsParsedWithRealitySecurity() {
        val uri = "vless://11111111-2222-3333-4444-555555555555@example.com:443" +
            "?encryption=none&security=reality&sni=cdn.example.com&fp=chrome" +
            "&pbk=abcdefghijklmnopqrstuvwxyz0123456789abcdefg&sid=0123&type=tcp&flow=xtls-rprx-vision#Node1"
        val node = accepted(uri)!!.node
        assertEquals(NodeProtocol.VLESS, node.protocol)
        assertEquals(Security.REALITY, node.security)
        assertEquals(443, node.port)
        assertEquals("cdn.example.com", node.sni)
        assertEquals("chrome", node.utlsFingerprint)
        assertTrue(node.realityPublicKey != null)
    }

    @Test
    fun vmessBase64JsonIsParsed() {
        val payload = """{"v":"2","ps":"vm","add":"vm.example.com","port":"8443","id":"11111111-2222-3333-4444-555555555555","aid":"0","scy":"auto","net":"ws","host":"vm.example.com","path":"/x","tls":"tls"}"""
        val encoded = java.util.Base64.getEncoder().encodeToString(payload.toByteArray())
        val node = accepted("vmess://$encoded")!!.node
        assertEquals(NodeProtocol.VMESS, node.protocol)
        assertEquals(8443, node.port)
        assertEquals(Transport.WS, node.transport)
        assertEquals(Security.TLS, node.security)
    }

    @Test
    fun shadowsocks2022IsParsed() {
        val userInfo = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("2022-blake3-aes-256-gcm:MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=".toByteArray())
        val node = accepted("ss://$userInfo@ss.example.com:8388#ss2022")!!.node
        assertEquals(NodeProtocol.SHADOWSOCKS, node.protocol)
        assertEquals(8388, node.port)
    }

    @Test
    fun hysteria2AndTuicAreRecognised() {
        val hy2 = accepted("hysteria2://password@hy.example.com:443?sni=hy.example.com&obfs=salamander&obfs-password=x#hy")!!.node
        assertEquals(NodeProtocol.HYSTERIA2, hy2.protocol)
        assertEquals(Security.TLS, hy2.security)
        val tuic = accepted("tuic://11111111-2222-3333-4444-555555555555:password@tuic.example.com:443?congestion_control=bbr&alpn=h3#tuic")!!.node
        assertEquals(NodeProtocol.TUIC, tuic.protocol)
    }

    @Test
    fun anytlsAndTrojanAreRecognised() {
        assertEquals(NodeProtocol.ANYTLS, accepted("anytls://pw@any.example.com:443?sni=any.example.com#a")!!.node.protocol)
        assertEquals(NodeProtocol.TROJAN, accepted("trojan://pw@tr.example.com:443?sni=tr.example.com#t")!!.node.protocol)
    }

    @Test
    fun unsupportedProtocolsAreRejectedWithSpecificCodes() {
        assertEquals(ReasonCode.UNSUPPORTED_SNELL, reason("snell://pw@h.example.com:443#x"))
        assertEquals(ReasonCode.UNSUPPORTED_SSR, reason("ssr://Zm9v"))
        assertEquals(ReasonCode.UNSUPPORTED_JUICITY, reason("juicity://uuid:pw@h.example.com:443#x"))
        assertEquals(ReasonCode.UNSUPPORTED_MIERU, reason("mieru://h.example.com:443#x"))
        assertEquals(ReasonCode.UNSUPPORTED_NAIVE, reason("naive+https://u:p@h.example.com:443#x"))
        assertEquals(ReasonCode.UNSUPPORTED_MTPROTO, reason("tg://proxy?server=1.2.3.4&port=443"))
    }

    @Test
    fun xhttpTransportIsRejected() {
        val uri = "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&type=xhttp#x"
        val outcome = NodeUriParser.parse(uri, false)
        assertTrue(outcome is ParseOutcome.Rejected)
        assertEquals(ReasonCode.UNSUPPORTED_XHTTP, (outcome as ParseOutcome.Rejected).reason)
    }

    @Test
    fun tuicV4IsRejectedAndV5Accepted() {
        assertEquals(
            ReasonCode.UNSUPPORTED_TUIC_V4,
            reason("tuic://11111111-2222-3333-4444-555555555555:token@h.example.com:443?token=v4token#v4"),
        )
        assertEquals(
            NodeProtocol.TUIC,
            accepted("tuic://11111111-2222-3333-4444-555555555555:token@h.example.com:443?congestion_control=bbr#v5")!!.node.protocol,
        )
    }

    @Test
    fun optInProtocolsAreGated() {
        assertEquals(ReasonCode.OPT_IN_PROTOCOL_DISABLED, reason("socks://dXNlcjpwYXNz@1.2.3.4:1080#s"))
        val optedIn = NodeUriParser.parse("socks://dXNlcjpwYXNz@1.2.3.4:1080#s", allowOptInProtocols = true)
        assertTrue(optedIn is ParseOutcome.Accepted)
    }

    @Test
    fun hostileInputsNeverThrow() {
        val inputs = listOf(
            "",
            "://",
            "vless://",
            "vless://@@@:99999#",
            "ss://" + "A".repeat(9000),
            "vmess://not-base64!!",
            "trojan://pw@[::1]:443#loopback",
            "vless://u@127.0.0.1:443#local",
            "vless://u@10.0.0.1:443#private",
            "vless://u@169.254.169.254:80#metadata",
            "Hysteria2://x@h.example.com:443#case",
            "\u0000\u0001\u0002",
            "vless://u@h.example.com:0#zero",
            "vless://u@h.example.com:65536#big",
        )
        for (input in inputs) {
            val outcome = NodeUriParser.parse(input, allowOptInProtocols = true)
            assertTrue(outcome is ParseOutcome.Rejected || outcome is ParseOutcome.Accepted)
        }
    }

    @Test
    fun privateAndLoopbackHostsAreBlocked() {
        assertEquals(ReasonCode.BLOCKED_HOST_LOOPBACK, reason("vless://11111111-2222-3333-4444-555555555555@127.0.0.1:443#a"))
        assertEquals(ReasonCode.BLOCKED_HOST_PRIVATE, reason("vless://11111111-2222-3333-4444-555555555555@192.168.1.10:443#a"))
        assertEquals(ReasonCode.BLOCKED_HOST_LINK_LOCAL, reason("vless://11111111-2222-3333-4444-555555555555@169.254.169.254:80#a"))
    }

    @Test
    fun sameServerWithDifferentRemarkHasTheSameFingerprint() {
        val a = accepted("vless://11111111-2222-3333-4444-555555555555@h.example.com:443?security=tls&sni=h.example.com#one")!!.node
        val b = accepted("vless://11111111-2222-3333-4444-555555555555@h.example.com:443?security=tls&sni=h.example.com#two")!!.node
        assertEquals(a.fingerprint, b.fingerprint)
    }

    @Test
    fun singBoxJsonOutboundIsMapped() {
        val document = """{"outbounds":[{"type":"vless","tag":"x","server":"h.example.com","server_port":443,"uuid":"11111111-2222-3333-4444-555555555555","tls":{"enabled":true,"server_name":"h.example.com"}}]}"""
        val result = SingBoxJsonParser.parse(document)
        assertEquals(1, result.nodes.size)
        val node = (result.nodes.first() as ParseOutcome.Accepted).node
        assertEquals(NodeProtocol.VLESS, node.protocol)
        assertEquals(Security.TLS, node.security)
    }

    @Test
    fun xrayDocumentIsDetectedAndNotImportedAsNodes() {
        val xray = """{"inbounds":[],"outbounds":[{"protocol":"vmess","settings":{"vnext":[]}}]}"""
        assertTrue(SingBoxJsonParser.isXrayDocument(xray))
        assertFalse(SingBoxJsonParser.isXrayDocument("""{"outbounds":[]}"""))
    }
}
