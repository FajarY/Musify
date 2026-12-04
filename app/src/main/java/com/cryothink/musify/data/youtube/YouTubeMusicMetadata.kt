package com.cryothink.musify.data.youtube

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import kotlin.coroutines.coroutineContext

/**
 * Song titles and artists exactly as YouTube Music lists them in a playlist.
 *
 * The regular YouTube playlist only has the video title and the uploading channel, so the
 * artist had to be guessed from titles like "Artist - Song" (and was wrong whenever a video
 * used "Song - Artist" or another layout). YouTube Music already knows the song's title and
 * artists, so we read them from its playlist page instead of parsing anything.
 */
class YouTubeMusicMetadata(private val client: OkHttpClient) {

    data class Song(val title: String, val artist: String?)

    /** videoId → song, for every song in the playlist. Throws on network or format errors. */
    suspend fun playlist(playlistId: String): Map<String, Song> = withContext(Dispatchers.IO) {
        val version = clientVersion()
        val songs = LinkedHashMap<String, Song>()
        val pending = ArrayDeque<String>()
        val seenTokens = HashSet<String>()

        parsePage(browse(version, JSONObject().put("browseId", "VL$playlistId")), songs, pending)
        var pages = 1
        while (pending.isNotEmpty() && pages < MAX_PAGES) {
            coroutineContext.ensureActive()
            val token = pending.removeFirst()
            if (!seenTokens.add(token)) continue
            parsePage(browse(version, JSONObject().put("continuation", token)), songs, pending)
            pages++
        }
        songs
    }

    private fun browse(version: String, body: JSONObject): JSONObject {
        body.put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", version)
                    .put("hl", "en")
                    .put("gl", "US"),
            ),
        )
        val request = Request.Builder()
            .url("$BASE/youtubei/v1/browse?prettyPrint=false")
            .post(body.toString().toRequestBody(JSON))
            .header("Origin", BASE)
            .header("Referer", "$BASE/")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", version)
            // Skip the EU cookie-consent redirect.
            .header("Cookie", "SOCS=CAE=")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("YouTube Music returned ${response.code}")
            return JSONObject(response.body.string())
        }
    }

    private fun clientVersion(): String =
        runCatching { YoutubeParsingHelper.getYoutubeMusicClientVersion() }
            .onFailure { Log.w(TAG, "Couldn't get the YouTube Music client version", it) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: FALLBACK_CLIENT_VERSION

    companion object {
        private const val TAG = "YouTubeMusicMetadata"
        private const val BASE = "https://music.youtube.com"
        private const val FALLBACK_CLIENT_VERSION = "1.20260804.16.00"
        private const val MAX_PAGES = 60
        private val JSON = "application/json".toMediaType()

        /**
         * Collects the playlist's songs and any continuation tokens (for the next pages) from one
         * response. Walks the whole tree rather than a fixed path, since YouTube moves things around.
         */
        fun parsePage(json: JSONObject, songs: MutableMap<String, Song>, tokens: MutableCollection<String>) {
            walk(json, songs, tokens)
        }

        private fun walk(node: Any?, songs: MutableMap<String, Song>, tokens: MutableCollection<String>) {
            when (node) {
                is JSONObject -> {
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = node.opt(key)
                        when {
                            key == "musicResponsiveListItemRenderer" && value is JSONObject -> song(value)?.let {
                                songs.putIfAbsent(it.first, it.second)
                            }
                            key == "continuationCommand" && value is JSONObject ->
                                value.optString("token").takeIf { it.isNotBlank() }?.let(tokens::add)
                            key == "nextContinuationData" && value is JSONObject ->
                                value.optString("continuation").takeIf { it.isNotBlank() }?.let(tokens::add)
                            else -> walk(value, songs, tokens)
                        }
                    }
                }
                is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), songs, tokens)
            }
        }

        /** One playlist row: column 1 is the title, column 2 the artists (or channel). */
        private fun song(row: JSONObject): Pair<String, Song>? {
            // Only rows that belong to the playlist have playlistItemData (suggestions don't).
            val videoId = row.optJSONObject("playlistItemData")?.optString("videoId")
                ?.takeIf { it.isNotBlank() } ?: return null
            val columns = row.optJSONArray("flexColumns") ?: return null
            val title = columnText(columns, 0)?.takeIf { it.isNotBlank() } ?: return null
            // Some layouts add details after a bullet ("Artist • 1.2M views"); keep the artist.
            val artist = columnText(columns, 1)?.substringBefore(" • ")?.trim()?.takeIf { it.isNotBlank() }
            return videoId to Song(title.trim(), artist)
        }

        private fun columnText(columns: JSONArray, index: Int): String? {
            val runs = columns.optJSONObject(index)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs") ?: return null
            return buildString {
                for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }
    }
}
