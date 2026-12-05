package com.personal.omnistore.data

import com.personal.omnistore.core.Hashes
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class Http {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    private fun request(url: String, headers: Map<String, String>): Request.Builder {
        require(url.startsWith("https://", ignoreCase = true)) { "Only HTTPS links are allowed" }
        val builder = Request.Builder().url(url).header("User-Agent", "OmniStore/1.0")
        headers.forEach { (name, value) -> builder.header(name, value) }
        return builder
    }

    private fun execute(request: Request): Response {
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            val hint = if (code == 403 || code == 429) " (rate limited or refused)" else ""
            throw IOException("HTTP $code from ${request.url.host}$hint")
        }
        return response
    }

    suspend fun text(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        execute(request(url, headers).build()).use(::readLimited)
    }

    data class Reply(
        val code: Int,
        val body: String,
        val etag: String?,
        val retryAfter: String?,
        val rateRemaining: String?,
        val rateReset: String?,
    )

    /** Like [text] but returns error and "not modified" replies instead of throwing. */
    suspend fun reply(
        url: String,
        headers: Map<String, String> = emptyMap(),
        form: Map<String, String>? = null,
    ): Reply = withContext(Dispatchers.IO) {
        val builder = request(url, headers)
        if (form != null) {
            val body = FormBody.Builder()
            form.forEach { (name, value) -> body.add(name, value) }
            builder.post(body.build())
        }
        client.newCall(builder.build()).execute().use { response ->
            Reply(
                code = response.code,
                body = readLimited(response),
                etag = response.header("ETag"),
                retryAfter = response.header("Retry-After"),
                rateRemaining = response.header("X-RateLimit-Remaining"),
                rateReset = response.header("X-RateLimit-Reset"),
            )
        }
    }

    /** The address reached after following redirects. */
    suspend fun finalUrl(url: String): String = withContext(Dispatchers.IO) {
        execute(request(url, emptyMap()).head().build()).use { it.request.url.toString() }
    }

    private fun readLimited(response: Response): String {
        val source = requireNotNull(response.body).source()
        // Guards against loading a large binary into memory by mistake.
        if (source.request(MAX_TEXT_BYTES + 1)) throw IOException("Response is too large")
        return source.buffer.readUtf8()
    }

    data class Head(val contentType: String, val fingerprint: String)

    suspend fun head(url: String): Head = withContext(Dispatchers.IO) {
        execute(request(url, emptyMap()).head().build()).use { response ->
            val parts = listOfNotNull(
                response.header("ETag"),
                response.header("Last-Modified"),
                response.header("Content-Length"),
            )
            Head(response.header("Content-Type").orEmpty(), parts.joinToString("|"))
        }
    }

    suspend fun download(
        url: String,
        target: File,
        sha256: String? = null,
        onProgress: (Int) -> Unit = {},
    ): Unit = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        try {
            execute(request(url, emptyMap()).build()).use { response ->
                val body = requireNotNull(response.body)
                val total = body.contentLength()
                var done = 0L
                var lastPercent = -1
                body.byteStream().use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            done += read
                            if (total > 0) {
                                val percent = (done * 100 / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
            }
            if (sha256 != null && !Hashes.sha256(target).equals(sha256, ignoreCase = true)) {
                throw SecurityException("Checksum mismatch for ${target.name}")
            }
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

    private companion object {
        const val MAX_TEXT_BYTES = 8L * 1024 * 1024
    }
}
