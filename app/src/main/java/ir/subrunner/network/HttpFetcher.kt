package ir.subrunner.network

import ir.subrunner.domain.Hashing
import ir.subrunner.domain.ReasonCode
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Catalog fetcher with SSRF protection, conditional GET, redirect validation and hard size caps.
 *
 * Redirects are followed manually so that every hop passes [UrlPolicy] and [SsrfGuard] again, and
 * the HTTP client uses a validating DNS implementation to defeat rebinding.
 */
class HttpFetcher(
    private val maxBytes: Int = MAX_BYTES,
    private val userAgent: String = USER_AGENT,
) {

    data class FetchResult(
        val ok: Boolean,
        val status: Int = 0,
        val finalUrl: String = "",
        val bytes: ByteArray? = null,
        val contentType: String? = null,
        val etag: String? = null,
        val lastModified: String? = null,
        val notModified: Boolean = false,
        val error: ReasonCode? = null,
        val detail: String = "",
    ) {
        val contentHash: String?
            get() = bytes?.let { Hashing.sha256Hex(it) }
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .dns(ValidatingDns)
        .build()

    suspend fun fetch(
        rawUrl: String,
        etag: String? = null,
        lastModified: String? = null,
        consentHosts: Set<String> = emptySet(),
    ): FetchResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        var currentUrl = rawUrl
        for (hop in 0..MAX_REDIRECTS) {
            val decision = UrlPolicy.decide(currentUrl, consentHosts)
            if (!decision.allowed) {
                return@withContext FetchResult(
                    ok = false,
                    finalUrl = currentUrl,
                    error = decision.reason ?: ReasonCode.SOURCE_BLOCKED_HOST,
                    detail = decision.note,
                )
            }
            val resolved = SsrfGuard.resolve(decision.host)
            if (resolved.isFailure) {
                val cause = resolved.exceptionOrNull()
                val reason = (cause as? SsrfGuard.BlockedHostException)?.reason ?: ReasonCode.SOURCE_FETCH_FAILED
                return@withContext FetchResult(ok = false, finalUrl = currentUrl, error = reason, detail = "dns")
            }

            val builder = Request.Builder()
                .url(decision.canonicalUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "text/plain, application/json, text/yaml, */*;q=0.5")
                .header("Accept-Encoding", "gzip")
            if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)

            val response = try {
                client.newCall(builder.build()).execute()
            } catch (e: IOException) {
                return@withContext FetchResult(
                    ok = false,
                    finalUrl = currentUrl,
                    error = ReasonCode.SOURCE_FETCH_FAILED,
                    detail = e.javaClass.simpleName,
                )
            }

            val redirectTarget: String? = response.use { result ->
                when {
                    result.code in 300..399 -> {
                        val location = result.header("Location")
                        if (location.isNullOrBlank()) {
                            return@withContext FetchResult(
                                ok = false,
                                status = result.code,
                                finalUrl = currentUrl,
                                error = ReasonCode.SOURCE_FETCH_FAILED,
                                detail = "redirect without location",
                            )
                        }
                        runCatching { java.net.URL(java.net.URL(currentUrl), location).toString() }.getOrNull()
                    }
                    result.code == 304 -> return@withContext FetchResult(
                        ok = true,
                        status = 304,
                        finalUrl = currentUrl,
                        notModified = true,
                        etag = etag,
                        lastModified = lastModified,
                    )
                    !result.isSuccessful -> return@withContext FetchResult(
                        ok = false,
                        status = result.code,
                        finalUrl = currentUrl,
                        error = ReasonCode.SOURCE_FETCH_FAILED,
                        detail = "http ${result.code}",
                    )
                    else -> {
                        val body = result.body
                            ?: return@withContext FetchResult(
                                ok = false,
                                status = result.code,
                                finalUrl = currentUrl,
                                error = ReasonCode.SOURCE_EMPTY,
                            )
                        val bytes = readBounded(body.byteStream(), maxBytes)
                            ?: return@withContext FetchResult(
                                ok = false,
                                status = result.code,
                                finalUrl = currentUrl,
                                error = ReasonCode.SOURCE_TOO_LARGE,
                                detail = "exceeds $maxBytes bytes",
                            )
                        return@withContext FetchResult(
                            ok = true,
                            status = result.code,
                            finalUrl = currentUrl,
                            bytes = bytes,
                            contentType = result.header("Content-Type"),
                            etag = result.header("ETag"),
                            lastModified = result.header("Last-Modified"),
                        )
                    }
                }
            }
            if (redirectTarget == null) {
                return@withContext FetchResult(
                    ok = false,
                    finalUrl = currentUrl,
                    error = ReasonCode.SOURCE_FETCH_FAILED,
                    detail = "invalid redirect target",
                )
            }
            currentUrl = redirectTarget
        }
        FetchResult(
            ok = false,
            finalUrl = currentUrl,
            error = ReasonCode.SOURCE_FETCH_FAILED,
            detail = "too many redirects",
        )
    }

    private fun readBounded(stream: java.io.InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream(minOf(limit, 1 shl 16))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        try {
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) return null
                out.write(buffer, 0, read)
            }
        } catch (e: IOException) {
            return null
        }
        return out.toByteArray()
    }

    private object ValidatingDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val reason = SsrfGuard.check(addresses)
            if (reason != null) throw IOException("blocked host: $reason")
            return addresses
        }
    }

    companion object {
        const val MAX_BYTES = 25 * 1024 * 1024
        const val MAX_REDIRECTS = 3
        const val USER_AGENT = "SubRunner/1.0.0 (+https://github.com/sinamoosazadeh/subrunner-android)"
    }
}
