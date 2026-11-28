package ir.subrunner.tester

import ir.subrunner.domain.FailCode
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Performs the genuine HTTPS probe through the running production engine.
 *
 * The request is issued through the engine's loopback SOCKS5 inbound (protected by per-session
 * random credentials), so a PASSED result can only be produced by traffic that actually traversed
 * the proxy that will later carry the user's traffic.
 */
class ProbeRunner {

    data class ProbeResult(
        val ok: Boolean,
        val status: Int? = null,
        val ttfbMs: Long? = null,
        val totalMs: Long = 0,
        val bodyBytes: Int = 0,
        val code: FailCode? = null,
        val detail: String = "",
        val endpoint: String = "",
    )

    fun probe(
        port: Int,
        username: String,
        password: String,
        endpoint: String,
        timeoutMs: Int,
        downloadLimitBytes: Int = 0,
    ): ProbeResult {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
        val credentials = Credentials.basic(username, password)
        val client = OkHttpClient.Builder()
            .proxy(proxy)
            .proxyAuthenticator(object : Authenticator {
                override fun authenticate(route: Route?, response: Response): Request? {
                    if (response.request.header("Proxy-Authorization") != null) return null
                    return response.request.newBuilder()
                        .header("Proxy-Authorization", credentials)
                        .build()
                }
            })
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .callTimeout((timeoutMs * 2).toLong(), TimeUnit.MILLISECONDS)
            .build()

        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", "SubRunner-Probe/1.0")
            .header("Cache-Control", "no-cache")
            .build()

        val startedAt = System.nanoTime()
        var ttfbMs: Long? = null
        return try {
            client.newCall(request).execute().use { response ->
                ttfbMs = (System.nanoTime() - startedAt) / 1_000_000
                val totalMs = (System.nanoTime() - startedAt) / 1_000_000
                if (response.code in 300..399) {
                    return ProbeResult(
                        ok = false,
                        status = response.code,
                        ttfbMs = ttfbMs,
                        totalMs = totalMs,
                        code = FailCode.PROBE_CAPTIVE,
                        detail = "unexpected redirect",
                        endpoint = endpoint,
                    )
                }
                if (response.code != 204 && response.code !in 200..299) {
                    return ProbeResult(
                        ok = false,
                        status = response.code,
                        ttfbMs = ttfbMs,
                        totalMs = totalMs,
                        code = FailCode.PROBE_BAD_STATUS,
                        detail = "http ${response.code}",
                        endpoint = endpoint,
                    )
                }
                val body = response.body
                var read = 0
                val buffer = ByteArray(16 * 1024)
                var firstChunk = true
                var suspicious = false
                if (body != null) {
                    body.byteStream().use { stream ->
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            read += count
                            if (firstChunk && read > 0) {
                                val head = String(buffer, 0, minOf(count, 256), Charsets.UTF_8).trim().lowercase()
                                if (head.startsWith("<") || head.contains("<html")) suspicious = true
                                firstChunk = false
                            }

                            if (downloadLimitBytes > 0 && read >= downloadLimitBytes) break
                            if (downloadLimitBytes == 0 && read >= 4096) break
                        }
                    }
                }
                val expectedEmpty = response.code == 204
                if (expectedEmpty && read > 0) {
                    return ProbeResult(
                        ok = false,
                        status = response.code,
                        ttfbMs = ttfbMs,
                        totalMs = (System.nanoTime() - startedAt) / 1_000_000,
                        bodyBytes = read,
                        code = FailCode.PROBE_CAPTIVE,
                        detail = "unexpected body",
                        endpoint = endpoint,
                    )
                }
                if (suspicious) {
                    return ProbeResult(
                        ok = false,
                        status = response.code,
                        ttfbMs = ttfbMs,
                        totalMs = (System.nanoTime() - startedAt) / 1_000_000,
                        bodyBytes = read,
                        code = FailCode.PROBE_CAPTIVE,
                        detail = "html interception",
                        endpoint = endpoint,
                    )
                }
                ProbeResult(
                    ok = true,
                    status = response.code,
                    ttfbMs = ttfbMs,
                    totalMs = (System.nanoTime() - startedAt) / 1_000_000,
                    bodyBytes = read,
                    endpoint = endpoint,
                )
            }
        } catch (e: IOException) {
            val message = (e.message ?: "").lowercase()
            val code = when {
                message.contains("timeout") || message.contains("timed out") -> FailCode.HANDSHAKE_TIMEOUT
                message.contains("socks") -> FailCode.TCP_TIMEOUT
                message.contains("ssl") || message.contains("certificate") -> FailCode.TLS_FAIL
                message.contains("eof") || message.contains("reset") -> FailCode.TCP_TIMEOUT
                else -> FailCode.TCP_TIMEOUT
            }
            ProbeResult(
                ok = false,
                ttfbMs = ttfbMs,
                totalMs = (System.nanoTime() - startedAt) / 1_000_000,
                code = code,
                detail = e.javaClass.simpleName,
                endpoint = endpoint,
            )
        } catch (e: Exception) {
            ProbeResult(
                ok = false,
                totalMs = (System.nanoTime() - startedAt) / 1_000_000,
                code = FailCode.UNKNOWN,
                detail = e.javaClass.simpleName,
                endpoint = endpoint,
            )
        }
    }

    /** Bounded throughput sample in kbit/s; only used by the confirmation stage. */
    fun download(port: Int, username: String, password: String, url: String, limitBytes: Int, timeoutMs: Int): Int {
        val result = probe(port, username, password, url, timeoutMs, limitBytes)
        if (!result.ok || result.totalMs <= 0) return 0
        val bitsPerMs = (result.bodyBytes.toLong() * 8L) / result.totalMs
        return bitsPerMs.toInt()
    }
}
