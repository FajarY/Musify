package com.cryothink.musify.sync

import com.cryothink.musify.data.youtube.NewPipeHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.coroutines.coroutineContext

class StreamForbiddenException(code: Int) : IOException("Stream request refused (HTTP $code)")

/**
 * Downloads a googlevideo stream in ranged chunks. Asking for the whole file at once gets
 * throttled to roughly real-time speed; chunks below ~10 MB download at full speed.
 * Partial files are kept as `<name>.part` so an interrupted download resumes where it stopped.
 */
class StreamDownloader(private val client: OkHttpClient) {

    suspend fun download(
        url: String,
        target: File,
        partFile: File,
        expectedLength: Long,
        onProgress: suspend (downloaded: Long, total: Long) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        target.parentFile?.mkdirs()
        var total = expectedLength
        RandomAccessFile(partFile, "rw").use { raf ->
            var downloaded = raf.length()
            if (total in 1..downloaded) downloaded = total // already complete
            raf.seek(downloaded)
            val buffer = ByteArray(64 * 1024)
            var lastReport = 0L

            while (total < 0 || downloaded < total) {
                coroutineContext.ensureActive()
                val end = downloaded + CHUNK_SIZE - 1
                val request = Request.Builder()
                    .url(url)
                    .headers(streamHeaders(url))
                    .header("Range", "bytes=$downloaded-$end")
                    .build()

                client.newCall(request).execute().use { response ->
                    when (response.code) {
                        206 -> {
                            parseTotal(response.header("Content-Range"))?.let { total = it }
                        }
                        200 -> {
                            // Server ignored the range: take the whole body from the start.
                            raf.setLength(0)
                            raf.seek(0)
                            downloaded = 0
                            total = response.body.contentLength()
                        }
                        416 -> {
                            if (downloaded > 0) {
                                total = downloaded
                                return@use
                            }
                            throw IOException("Server rejected the byte range")
                        }
                        401, 403 -> throw StreamForbiddenException(response.code)
                        else -> throw IOException("HTTP ${response.code} while downloading")
                    }

                    val source = response.body.byteStream()
                    var chunkBytes = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        chunkBytes += read
                        if (downloaded - lastReport > 128 * 1024) {
                            lastReport = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                    if (chunkBytes == 0L && response.code == 206) {
                        throw IOException("Stream ended early")
                    }
                    if (response.code == 200) total = downloaded
                }
            }
            onProgress(downloaded, total)
        }

        if (target.exists()) target.delete()
        if (!partFile.renameTo(target)) {
            partFile.copyTo(target, overwrite = true)
            partFile.delete()
        }
        target.length()
    }

    private fun streamHeaders(url: String): okhttp3.Headers {
        val builder = okhttp3.Headers.Builder()
        val ua = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
            YoutubeParsingHelper.getVisionOsUserAgent(null)
        } else {
            NewPipeHttp.USER_AGENT
        }
        builder.add("User-Agent", ua)
        if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
            builder.add("Origin", "https://www.youtube.com")
            builder.add("Referer", "https://www.youtube.com/")
        }
        builder.add("Accept-Encoding", "identity")
        return builder.build()
    }

    private fun parseTotal(contentRange: String?): Long? =
        contentRange?.substringAfterLast('/')?.trim()?.toLongOrNull()

    companion object {
        private const val CHUNK_SIZE = 4L * 1024 * 1024
    }
}
