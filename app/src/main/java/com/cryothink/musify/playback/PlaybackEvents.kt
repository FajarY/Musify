package com.cryothink.musify.playback

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Tells the playback service that a song's files changed (e.g. its video was downloaded or
 * deleted), so queue entries for it are rebuilt without stopping playback.
 */
object PlaybackEvents {
    private val _trackChanged = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val trackChanged: SharedFlow<String> = _trackChanged.asSharedFlow()

    fun trackChanged(videoId: String) {
        _trackChanged.tryEmit(videoId)
    }
}
