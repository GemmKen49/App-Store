package com.personal.omnistore.core

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Downloads into "<name>.part" and continues from where it stopped using HTTP range requests.
 * The finished file only gets its real name once it is complete and passes its checksum.
 */
object ResumableDownload {
    class Reply(
        val code: Int,
        val contentRange: String?,
        /** Length of this body, or -1 when unknown. */
        val length: Long,
        /** Strong ETag or Last-Modified, used to detect that the file changed on the server. */
        val validator: String?,
        val body: InputStream,
        private val closer: Closeable = body,
    ) : Closeable {
        override fun close() = closer.close()
    }

    private data class Saved(val total: Long, val validator: String?)

    private val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)")

    fun partFile(target: File) = File(target.path + ".part")

    private fun metaFile(target: File) = File(target.path + ".meta")

    fun discard(target: File) {
        partFile(target).delete()
        metaFile(target).delete()
    }

    /**
     * @param sameFileAssured the caller knows a given name and length always means the same content,
     * even though the address may change between attempts.
     */
    fun run(
        target: File,
        sha256: String?,
        sameFileAssured: Boolean,
        open: (Map<String, String>) -> Reply,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit = {},
    ) {
        if (target.exists()) {
            if (sha256 == null || Hashes.sha256(target).equals(sha256, ignoreCase = true)) return
            target.delete()
        }
        target.parentFile?.mkdirs()
        val part = partFile(target)
        val meta = metaFile(target)
        val saved = runCatching {
            val lines = meta.readLines()
            Saved(lines[0].toLong(), lines.getOrNull(1)?.takeIf { it.isNotEmpty() })
        }.getOrNull()

        var have = if (saved != null && part.exists()) part.length() else 0L
        // Without a way to tell whether the file changed, mixing old and new bytes is too risky.
        if (saved?.validator == null && sha256 == null && !sameFileAssured) have = 0L

        val complete = saved != null && saved.total > 0 && have == saved.total
        if (!complete) {
            val headers = buildMap {
                put("Accept-Encoding", "identity")
                if (have > 0) {
                    put("Range", "bytes=$have-")
                    if (!sameFileAssured) saved?.validator?.let { put("If-Range", it) }
                }
            }
            open(headers).use { reply ->
                if (reply.code == 416) {
                    discard(target)
                    throw IOException("The server could not continue the download; starting again")
                }
                if (reply.code != 200 && reply.code != 206) {
                    throw HttpException(reply.code, "HTTP ${reply.code} while downloading")
                }
                val append = reply.code == 206
                val total: Long
                if (append) {
                    val match = reply.contentRange?.let(range::find)
                    val start = match?.groupValues?.get(1)?.toLongOrNull()
                    val size = match?.groupValues?.get(3)?.toLongOrNull()
                    if (start != have || size == null || (saved != null && saved.total > 0 && size != saved.total)) {
                        discard(target)
                        throw IOException("The file changed on the server; starting again")
                    }
                    total = size
                } else {
                    have = 0L
                    total = reply.length
                }
                val validator = reply.validator ?: if (append) saved?.validator else null
                meta.writeText("$total\n${validator.orEmpty()}")

                var done = have
                var lastPercent = -1
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val read = reply.body.read(buffer)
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
                if (total > 0 && done < total) throw IOException("The connection closed early")
                if (total > 0 && done > total) {
                    discard(target)
                    throw IOException("The download was longer than expected")
                }
            }
        }
        if (sha256 != null && !Hashes.sha256(part).equals(sha256, ignoreCase = true)) {
            discard(target)
            throw SecurityException("Checksum mismatch for ${target.name}")
        }
        if (!part.renameTo(target)) throw IOException("Could not save ${target.name}")
        meta.delete()
    }
}
