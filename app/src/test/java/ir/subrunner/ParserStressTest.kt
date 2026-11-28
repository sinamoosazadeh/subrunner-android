package ir.subrunner

import ir.subrunner.domain.ParseOutcome
import ir.subrunner.parser.NodeUriParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Deterministic parser campaign.
 *
 * Properties asserted for every generated input:
 *  1. the parser never throws,
 *  2. the result is always Accepted or Rejected (total function),
 *  3. parsing is pure: the same input yields the same classification twice,
 *  4. accepted nodes always carry a non-empty host, a sane port and a 64-hex fingerprint.
 */
class ParserStressTest {

    private fun corpus(): List<String> {
        val path = System.getProperty("subrunner.stress.corpus")
        val limit = System.getProperty("subrunner.stress.cases")?.toIntOrNull()
        val file = if (path != null) File(path, "uris.txt") else null
        if (file == null || !file.isFile) {
            // Small built-in corpus so the test is meaningful without the generator.
            return listOf(
                "vless://11111111-2222-3333-4444-555555555555@example.com:443?security=tls&sni=example.com#a",
                "vmess://not-base64",
                "ss://YWVzLTI1Ni1nY206cGFzcw@1.2.3.4:8388#b",
                "tuic://11111111-2222-3333-4444-555555555555:pw@h.example.com:443#c",
                "",
                "://",
                "snell://x@h.example.com:443#d",
            )
        }
        val lines = file.readLines(Charsets.UTF_8)
        return if (limit != null) lines.take(limit) else lines
    }

    @Test
    fun everyGeneratedInputIsClassifiedWithoutThrowing() {
        val inputs = corpus()
        var accepted = 0
        var rejected = 0
        for (input in inputs) {
            val first = NodeUriParser.parse(input, allowOptInProtocols = true)
            val second = NodeUriParser.parse(input, allowOptInProtocols = true)
            assertEquals(
                "non-deterministic classification for input starting '${input.take(40)}'",
                first::class.java,
                second::class.java,
            )
            when (first) {
                is ParseOutcome.Accepted -> {
                    accepted++
                    val node = first.node
                    assertTrue(node.host.isNotBlank())
                    assertTrue(node.port in 1..65535)
                    assertTrue(node.fingerprint.length == 64)
                    assertEquals(node.fingerprint, second.let { (it as ParseOutcome.Accepted).node.fingerprint })
                }
                is ParseOutcome.Rejected -> rejected++
            }
        }
        assertTrue("corpus must not be empty", inputs.isNotEmpty())
        assertTrue("expected at least one accepted input", accepted > 0)
        assertTrue("expected at least one rejected input", rejected > 0)
    }
}
