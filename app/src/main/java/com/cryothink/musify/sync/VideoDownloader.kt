package com.cryothink.musify.sync

import com.cryothink.musify.data.LibraryRepository
import com.cryothink.musify.data.VideoQuality
import com.cryothink.musify.data.youtube.YouTubeSource
import com.cryothink.musify.playback.PlaybackEvents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.util.Collections

/**
 * Downloads a song's video-only stream next to its audio. The two files are played together,
 * so nothing is merged or re-encoded on the phone.
 */
class VideoDownloader(
    private val repo: LibraryRepository,
    private val youtube: YouTubeSource,
    private val streams: StreamDownloader,
) {
    /** videoId -> fraction 0..1 (or -1 while the stream is being looked up). */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private val inFlight = Collections.synchronizedSet(HashSet<String>())

    /**
     * Returns false if the song is gone or another job is already downloading it.
     * Throws on failure (see [com.cryothink.musify.data.youtube.UnavailableException] and friends).
     */
    suspend fun download(videoId: String, quality: VideoQuality): Boolean {
        if (!inFlight.add(videoId)) return false
        _progress.update { it + (videoId to -1f) }
        try {
            val track = repo.getTrack(videoId) ?: return false
            if (track.videoPath?.let { File(it).exists() } == true) return true

            val video = youtube.resolveVideo(videoId, quality)
            val dir = repo.videoDir
            dir.mkdirs()
            val target = File(dir, "$videoId.${video.extension}")
            val part = File(dir, "$videoId.${video.itag}.part")
            dir.listFiles { f -> f.name.startsWith("$videoId.") && f.name.endsWith(".part") && f != part }
                ?.forEach { it.delete() }

            val size = streams.download(video.url, target, part, video.contentLength) { done, total ->
                val fraction = if (total > 0) done.toFloat() / total else -1f
                _progress.update { it + (videoId to fraction) }
            }

            val current = repo.getTrack(videoId)
            if (current == null) {
                // Removed from the library while downloading.
                target.delete()
                return false
            }
            current.videoPath?.takeIf { it != target.path }?.let { File(it).delete() }
            repo.updateTrack(current.copy(videoPath = target.path, videoSize = size, videoHeight = video.height))
            PlaybackEvents.trackChanged(videoId)
            return true
        } finally {
            inFlight.remove(videoId)
            _progress.update { it - videoId }
        }
    }

    fun isDownloading(videoId: String) = videoId in inFlight
}
