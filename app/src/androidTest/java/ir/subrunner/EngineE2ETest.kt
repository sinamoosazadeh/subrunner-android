package ir.subrunner

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SystemProxyStatus
import ir.subrunner.domain.ParseOutcome
import ir.subrunner.engine.DnsConfig
import ir.subrunner.engine.DnsServerType
import ir.subrunner.engine.EngineValidation
import ir.subrunner.engine.LibboxBootstrap
import ir.subrunner.engine.LibboxEngine
import ir.subrunner.engine.ProbeInbound
import ir.subrunner.parser.NodeUriParser
import ir.subrunner.tester.ProbeRunner
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.security.SecureRandom

/**
 * Manual end-to-end test against the owner's own server.
 *
 * It is never run by CI (no emulator, no secret in the build). Run it on a real device with:
 *
 *   ./gradlew connectedDebugAndroidTest \
 *     -Pandroid.testInstrumentationRunnerArguments.subrunner.e2e.uri='vless://…'
 *
 * Without the argument the test is skipped, so a normal instrumentation run stays green. The URI is
 * never printed; only the pass/fail classification and the measured timings are.
 */
@RunWith(AndroidJUnit4::class)
class EngineE2ETest {

    private val handler = object : CommandServerHandler {
        override fun serviceStop() = Unit
        override fun serviceReload() = Unit
        override fun getSystemProxyStatus(): SystemProxyStatus? = SystemProxyStatus()
        override fun setSystemProxyEnabled(isEnabled: Boolean) = Unit
        override fun triggerNativeCrash() = Unit
        override fun writeDebugMessage(message: String?) = Unit
        override fun connectSSHAgent(): Int = -1
    }

    @Test
    fun probeThroughTheRealEngine() {
        val arguments = InstrumentationRegistry.getArguments()
        val uri = arguments.getString("subrunner.e2e.uri")
        assumeTrue("no SUBRUNNER_E2E URI supplied; skipping", !uri.isNullOrBlank())
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val parsed = NodeUriParser.parse(uri!!, allowOptInProtocols = false)
        assertTrue("URI rejected: $parsed", parsed is ParseOutcome.Accepted)
        val node = (parsed as ParseOutcome.Accepted).node

        LibboxBootstrap.ensure(context, "e2e")
        val engine = LibboxEngine()
        val port = freePort()
        val random = SecureRandom()
        val user = "e2e" + random.nextInt(100000)
        val password = (1..16).map { "0123456789abcdef"[random.nextInt(16)] }.joinToString("")

        val config = engine.buildProbeConfig(node, ProbeInbound(port, user, password))
        val validation = engine.validate(config)
        assertTrue("engine rejected the generated config: $validation", validation is EngineValidation.Ok)

        val platform = ir.subrunner.engine.BasePlatformInterface()
        val server = CommandServer(handler, platform)
        server.start()
        try {
            server.startOrReloadService(config, OverrideOptions())
            val result = ProbeRunner().probe(
                port = port,
                username = user,
                password = password,
                endpoint = "https://cp.cloudflare.com/generate_204",
                timeoutMs = 10_000,
            )
            android.util.Log.i(
                "SubRunnerE2E",
                "engine=${engine.version} status=${result.status} ttfb=${result.ttfbMs} ok=${result.ok} code=${result.code}",
            )
            assertTrue("probe failed: ${result.code} ${result.detail}", result.ok)
        } finally {
            runCatching { server.closeService() }
            runCatching { server.close() }
        }
    }

    private fun freePort(): Int {
        ServerSocket().use { socket ->
            socket.bind(InetSocketAddress("127.0.0.1", 0))
            return socket.localPort
        }
    }
}
