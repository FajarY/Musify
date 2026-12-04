package com.cryothink.musify.playback

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Tells the playback service that a song changed (its video was downloaded or deleted, or its
 * title or artist was updated), so queue entries for it are rebuilt without stopping playback.
 */
object PlaybackEvents {
    private val _trackChanged = MutableSharedFlow<String>(
        // A sync can rename a whole playlist at once.
        extraBufferCapacity = 1024,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val trackChanged: SharedFlow<String> = _trackChanged.asSharedFlow()

    fun trackChanged(videoId: String) {
        _trackChanged.tryEmit(videoId)
    }
}
