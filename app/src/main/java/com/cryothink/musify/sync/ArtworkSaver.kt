package com.cryothink.musify.sync

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Saves a square cover image for a track. YouTube thumbnails are 16:9; we take the
 * centre square of a letterbox-free variant so covers look right in lists, the
 * player, the notification and the lock screen.
 */
class ArtworkSaver(private val client: OkHttpClient, private val dir: File) {

    suspend fun save(videoId: String, fallbackUrl: String?): File? = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = File(dir, "$videoId.jpg")
        val candidates = listOfNotNull(
            "https://i.ytimg.com/vi/$videoId/maxresdefault.jpg",
            "https://i.ytimg.com/vi/$videoId/hq720.jpg",
            "https://i.ytimg.com/vi/$videoId/mqdefault.jpg",
            fallbackUrl,
        )
        for (url in candidates) {
            val bitmap = runCatching { fetch(url) }.getOrNull() ?: continue
            val square = cropSquare(bitmap)
            target.outputStream().use { square.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (square !== bitmap) square.recycle()
            bitmap.recycle()
            return@withContext target
        }
        null
    }

    private fun fetch(url: String): Bitmap? {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val bytes = response.body.bytes()
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
    }

    private fun cropSquare(src: Bitmap): Bitmap {
        val side = minOf(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val cropped = Bitmap.createBitmap(src, x, y, side, side)
        if (side <= MAX_SIZE) return cropped
        val scaled = Bitmap.createScaledBitmap(cropped, MAX_SIZE, MAX_SIZE, true)
        if (scaled !== cropped) cropped.recycle()
        return scaled
    }

    companion object {
        private const val MAX_SIZE = 720
    }
}
