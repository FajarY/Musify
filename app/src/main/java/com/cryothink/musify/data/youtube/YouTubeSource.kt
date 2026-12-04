package com.cryothink.musify.data.youtube

import com.cryothink.musify.BuildConfig

import com.cryothink.musify.data.AudioQuality
import com.cryothink.musify.data.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.MediaFormat
import kotlin.coroutines.coroutineContext

data class RemoteTrack(
    val videoId: String,
    /** The song's title, as YouTube Music lists it (the video title when it isn't listed there). */
    val title: String,
    /** The song's artists, as YouTube Music lists them (the channel when it isn't listed there). */
    val artist: String,
    /** The video's own title on YouTube. */
    val videoTitle: String,
    val uploader: String?,
    val durationSec: Long,
    val thumbnailUrl: String?,
    /** True when [title] and [artist] came from YouTube Music. */
    val fromMusic: Boolean,
)

data class RemotePlaylist(
    val id: String,
    val title: String,
    val uploader: String?,
    val thumbnailUrl: String?,
    val tracks: List<RemoteTrack>,
)

data class ResolvedAudio(
    val url: String,
    val extension: String,
    val format: String,
    val bitrate: Int,
    val itag: Int,
    val contentLength: Long,
    val title: String,
    val uploader: String?,
    val durationSec: Long,
)

data class ResolvedVideo(
    val url: String,
    val extension: String,
    val height: Int,
    val itag: Int,
    val contentLength: Long,
)

/** The video can't be downloaded at all (private, removed, age/region restricted, premium...). */
class UnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** YouTube asked for a captcha / is rate limiting us: stop and try again later. */
class RateLimitedException(cause: Throwable? = null) :
    Exception("YouTube is limiting downloads from this network. Try again in a while.", cause)

class YouTubeSource(private val music: YouTubeMusicMetadata) {
    private val service = ServiceList.YouTube

    suspend fun fetchPlaylist(id: String): RemotePlaylist = withContext(Dispatchers.IO) {
        val url = PlaylistLink.canonicalUrl(id)
        try {
            val info = PlaylistInfo.getInfo(service, url)
            val items = info.relatedItems.toMutableList()
            var page: Page? = info.nextPage
            while (Page.isValid(page)) {
                coroutineContext.ensureActive()
                val more = PlaylistInfo.getMoreItems(service, url, page)
                items += more.items
                page = more.nextPage
            }
            // Titles and artists as YouTube Music shows them. If that fails, the playlist still
            // syncs with the plain video titles (and existing songs keep their names).
            val songs = try {
                music.playlist(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("YouTubeSource", "YouTube Music details for $id unavailable", e)
                emptyMap()
            }
            RemotePlaylist(
                id = id,
                title = info.name,
                uploader = info.uploaderName?.takeIf { it.isNotBlank() },
                thumbnailUrl = bestImage(info.thumbnails),
                tracks = items.mapNotNull { it.toRemoteTrack(songs) }.distinctBy { it.videoId },
            )
        } catch (e: ReCaptchaException) {
            throw RateLimitedException(e)
        } catch (e: SignInConfirmNotBotException) {
            // "Sign in to confirm you're not a bot": YouTube is blocking this network for now.
            throw RateLimitedException(e)
        } catch (e: ContentNotAvailableException) {
            throw UnavailableException("This playlist is private or no longer exists", e)
        }
    }

    suspend fun resolveAudio(videoId: String, quality: AudioQuality): ResolvedAudio =
        withContext(Dispatchers.IO) {
            val info = try {
                StreamInfo.getInfo(service, PlaylistLink.watchUrl(videoId))
            } catch (e: ReCaptchaException) {
                throw RateLimitedException(e)
            } catch (e: SignInConfirmNotBotException) {
                // "Sign in to confirm you're not a bot": YouTube is blocking this network for now.
                throw RateLimitedException(e)
            } catch (e: ContentNotAvailableException) {
                throw UnavailableException(e.message?.takeIf { it.length < 120 } ?: "Video unavailable", e)
            }

            val progressive = info.audioStreams.filter {
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl
            }
            val original = progressive.filter {
                it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
            }.ifEmpty { progressive }
            if (original.isEmpty()) throw UnavailableException("No downloadable audio stream")

            val chosen = when (quality) {
                AudioQuality.HIGH -> original.maxWith(
                    compareBy<AudioStream> { it.kbps() }.thenBy { if (it.isOpus()) 1 else 0 },
                )
                AudioQuality.DATA_SAVER -> original.minWith(
                    compareBy<AudioStream> { it.kbps() }.thenBy { if (it.isOpus()) 0 else 1 },
                )
            }

            ResolvedAudio(
                url = chosen.content,
                extension = if (chosen.format == MediaFormat.M4A) "m4a" else "webm",
                format = if (chosen.isOpus()) "Opus" else chosen.format?.getName() ?: "Audio",
                bitrate = chosen.kbps(),
                itag = chosen.itag,
                contentLength = chosen.itagItem?.contentLength ?: -1L,
                title = info.name,
                uploader = info.uploaderName,
                durationSec = info.duration,
            )
        }

    /**
     * Picks the video-only stream to download: the tallest at or below [quality] (or the smallest
     * if none is), preferring H.264/MP4 because every phone decodes it in hardware, and avoiding
     * AV1, which many phones can only decode slowly in software.
     */
    suspend fun resolveVideo(videoId: String, quality: VideoQuality): ResolvedVideo =
        withContext(Dispatchers.IO) {
            val info = try {
                StreamInfo.getInfo(service, PlaylistLink.watchUrl(videoId))
            } catch (e: ReCaptchaException) {
                throw RateLimitedException(e)
            } catch (e: SignInConfirmNotBotException) {
                // "Sign in to confirm you're not a bot": YouTube is blocking this network for now.
                throw RateLimitedException(e)
            } catch (e: ContentNotAvailableException) {
                throw UnavailableException(e.message?.takeIf { it.length < 120 } ?: "Video unavailable", e)
            }
            val progressive = info.videoOnlyStreams.filter {
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.height > 0
            }
            val decodable = progressive.filter { it.codec?.startsWith("av01") != true }.ifEmpty { progressive }
            if (decodable.isEmpty()) throw UnavailableException("No downloadable video stream")

            val atOrBelow = decodable.filter { it.height <= quality.maxHeight }
            val height = atOrBelow.maxOfOrNull { it.height } ?: decodable.minOf { it.height }
            val chosen = decodable.filter { it.height == height }.maxWith(
                compareBy<VideoStream> { if (it.format == MediaFormat.MPEG_4) 1 else 0 }
                    .thenBy { it.bitrate },
            )
            ResolvedVideo(
                url = chosen.content,
                extension = if (chosen.format == MediaFormat.MPEG_4) "mp4" else "webm",
                height = chosen.height,
                itag = chosen.itag,
                contentLength = chosen.itagItem?.contentLength ?: -1L,
            )
        }

    /**
     * Finds the YouTube Music "song" upload of a track. Music videos are often blocked or
     * age-gated on YouTube while the auto-generated song upload (a different video id) plays
     * fine on YouTube Music. Only accepts a result of about the same length, and never [excludeId].
     */
    suspend fun findOnYouTubeMusic(title: String, artist: String, durationSec: Long, excludeId: String): String? =
        withContext(Dispatchers.IO) {
            val query = listOf(artist, title).filter { it.isNotBlank() && it != "Unknown artist" }.joinToString(" ")
            if (query.isBlank()) return@withContext null
            val search = try {
                service.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")
                    .also { it.fetchPage() }
            } catch (e: ReCaptchaException) {
                throw RateLimitedException(e)
            } catch (e: SignInConfirmNotBotException) {
                // "Sign in to confirm you're not a bot": YouTube is blocking this network for now.
                throw RateLimitedException(e)
            }
            val items = search.initialPage.items.filterIsInstance<StreamInfoItem>()
            if (BuildConfig.DEBUG) {
                android.util.Log.d("YouTubeSource", "YTM \"$query\" ($durationSec s): " +
                    items.take(5).joinToString { "${it.name} / ${it.uploaderName} (${it.duration}s)" })
            }
            items
                .take(5)
                .firstNotNullOfOrNull { item ->
                    val id = runCatching { service.streamLHFactory.getId(item.url) }.getOrNull()
                    id?.takeIf { it != excludeId && sameLength(durationSec, item.duration) }
                }
        }

    private fun sameLength(expected: Long, actual: Long): Boolean {
        if (expected <= 0 || actual <= 0) return false
        val tolerance = maxOf(6L, expected * 3 / 100)
        return kotlin.math.abs(expected - actual) <= tolerance
    }

    private fun AudioStream.kbps(): Int =
        (if (averageBitrate > 0) averageBitrate else bitrate / 1000).coerceAtLeast(0)

    private fun AudioStream.isOpus(): Boolean =
        format == MediaFormat.WEBMA_OPUS || format == MediaFormat.WEBMA || codec?.contains("opus") == true

    private fun Any.toRemoteTrack(songs: Map<String, YouTubeMusicMetadata.Song>): RemoteTrack? {
        val item = this as? StreamInfoItem ?: return null
        val id = runCatching { service.streamLHFactory.getId(item.url) }.getOrNull() ?: return null
        if (item.name.equals("[Private video]", true) || item.name.equals("[Deleted video]", true)) {
            return null
        }
        val song = songs[id]
        val uploader = item.uploaderName?.takeIf { it.isNotBlank() }
        return RemoteTrack(
            videoId = id,
            title = song?.title ?: item.name,
            artist = song?.artist ?: uploader?.removeSuffix(" - Topic") ?: "Unknown artist",
            videoTitle = item.name,
            uploader = uploader,
            durationSec = item.duration.coerceAtLeast(0),
            thumbnailUrl = bestImage(item.thumbnails),
            fromMusic = song != null,
        )
    }

    private fun bestImage(images: List<Image>?): String? =
        images?.maxByOrNull { it.height.coerceAtLeast(0) }?.url
}
