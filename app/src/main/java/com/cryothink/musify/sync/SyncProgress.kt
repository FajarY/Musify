package com.cryothink.musify.sync

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class SyncProgress(
    val running: Boolean = false,
    /** Playlists the current job was started for (refresh or download of their songs). */
    val playlistIds: Set<String> = emptySet(),
    /** Playlist being checked against YouTube right now, if any. */
    val checkingPlaylistId: String? = null,
    val totalDownloads: Int = 0,
    val finishedDownloads: Int = 0,
    val failedDownloads: Int = 0,
    /** videoId -> fraction 0..1, or -1 while the stream is being resolved. */
    val active: Map<String, Float> = emptyMap(),
    /** Playlists with songs (or videos) in the current download; only these show progress. */
    val downloadingPlaylistIds: Set<String> = emptySet(),
    /** Video phase (only when "Download videos" is on). */
    val totalVideos: Int = 0,
    val finishedVideos: Int = 0,
) {
    val isDownloadingVideos: Boolean get() = running && totalVideos > 0
    val isDownloading: Boolean get() = running && totalDownloads > 0
    val overallFraction: Float
        get() {
            if (totalDownloads == 0) return 0f
            val partial = active.values.sumOf { it.coerceAtLeast(0f).toDouble() }.toFloat()
            return ((finishedDownloads + failedDownloads + partial) / totalDownloads).coerceIn(0f, 1f)
        }
}

/** Live state of the running sync job. The worker runs in-process, so memory is enough here. */
object SyncTracker {
    private val _progress = MutableStateFlow(SyncProgress())
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    private val _messages = MutableSharedFlow<String>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** One-off messages for a snackbar ("2 new songs in Chill"). */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    fun update(transform: (SyncProgress) -> SyncProgress) = _progress.update(transform)
    fun reset() { _progress.value = SyncProgress() }
    fun message(text: String) { _messages.tryEmit(text) }
}
