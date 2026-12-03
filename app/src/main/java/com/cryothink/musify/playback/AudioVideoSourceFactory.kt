package com.cryothink.musify.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.File

/**
 * Plays a song's audio file, and when it has a downloaded video-only file, plays both together
 * (YouTube serves HD video and audio as separate streams, so they're never muxed on the phone).
 * The video track stays disabled unless the full player is showing it.
 */
@OptIn(UnstableApi::class)
class AudioVideoSourceFactory(context: Context) : MediaSource.Factory {
    private val default = DefaultMediaSourceFactory(context)
    private val progressive = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val audio = default.createMediaSource(mediaItem)
        val videoPath = videoPathOf(mediaItem)
        val source = if (videoPath == null) {
            audio
        } else {
            val video = progressive.createMediaSource(MediaItem.fromUri(Uri.fromFile(File(videoPath))))
            MergingMediaSource(audio, video)
        }
        return TrackSource(source, videoPath)
    }

    /**
     * Media3 updates an item in place when the new item looks compatible (same audio file),
     * which would keep the old audio-only source after a video is downloaded (frozen artwork
     * instead of video until the song is loaded again). Only allow that when the video didn't
     * change, so adding or removing a video rebuilds the source.
     */
    private class TrackSource(source: MediaSource, private val videoPath: String?) : WrappingMediaSource(source) {
        override fun canUpdateMediaItem(mediaItem: MediaItem): Boolean =
            videoPathOf(mediaItem) == videoPath && super.canUpdateMediaItem(mediaItem)
    }

    private companion object {
        fun videoPathOf(item: MediaItem): String? =
            item.mediaMetadata.extras?.getString(EXTRA_VIDEO_PATH)?.takeIf { File(it).exists() }
    }

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
        default.setDrmSessionManagerProvider(provider)
        progressive.setDrmSessionManagerProvider(provider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
        default.setLoadErrorHandlingPolicy(policy)
        progressive.setLoadErrorHandlingPolicy(policy)
        return this
    }

    override fun getSupportedTypes(): IntArray = default.supportedTypes
}
