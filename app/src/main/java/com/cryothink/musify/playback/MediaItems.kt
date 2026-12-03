package com.cryothink.musify.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.cryothink.musify.data.db.TrackEntity
import java.io.File
import java.util.UUID

/**
 * Key in the metadata extras holding a per-queue-entry id. The same song can be queued several
 * times; this id tells the copies apart (e.g. so removing one copy doesn't touch the others).
 */
const val EXTRA_QUEUE_UID = "queueUid"

/** Local video-only file to play alongside the audio (see [AudioVideoSourceFactory]). */
const val EXTRA_VIDEO_PATH = "videoPath"

fun newQueueUid(): String = UUID.randomUUID().toString()

/** The queue-entry id of an item, if it has one. */
val MediaItem.queueUid: String? get() = mediaMetadata.extras?.getString(EXTRA_QUEUE_UID)

/** Metadata-only item a controller sends; the session resolves the file itself. */
fun TrackEntity.toRequestItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(videoId)
        .setMediaMetadata(metadata(newQueueUid()))
        .build()

/** Fully playable item, built inside the service from the local file. */
fun TrackEntity.toPlayableItem(queueUid: String? = null): MediaItem? {
    val path = filePath ?: return null
    val file = File(path)
    if (!file.exists()) return null
    return MediaItem.Builder()
        .setMediaId(videoId)
        .setUri(Uri.fromFile(file))
        .setMediaMetadata(metadata(queueUid ?: newQueueUid()))
        .build()
}

private fun TrackEntity.metadata(queueUid: String): MediaMetadata =
    MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setDisplayTitle(title)
        .setArtworkUri(artworkPath?.let { Uri.fromFile(File(it)) })
        .setDurationMs(durationSec.takeIf { it > 0 }?.times(1000))
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(
            Bundle().apply {
                putString("videoId", videoId)
                putString(EXTRA_QUEUE_UID, queueUid)
                videoPath?.takeIf { File(it).exists() }?.let { putString(EXTRA_VIDEO_PATH, it) }
            },
        )
        .build()
