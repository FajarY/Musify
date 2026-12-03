package com.cryothink.musify.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import android.os.Bundle
import com.google.common.util.concurrent.ListenableFuture
import com.cryothink.musify.data.db.TrackEntity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

data class NowPlaying(
    val mediaId: String,
    val title: String,
    val artist: String,
    val artworkUri: Uri?,
)

data class QueueEntry(
    /** Unique per queue entry, even when the same song is queued more than once. */
    val uid: String,
    val index: Int,
    val mediaId: String,
    val title: String,
    val artist: String,
    val artworkUri: Uri?,
)

data class PlayerUiState(
    val current: NowPlaying? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    /** Queue in play order (respects shuffle). */
    val queue: List<QueueEntry> = emptyList(),
    val queuePosition: Int = 0,
    val sourceName: String? = null,
    val hasNext: Boolean = false,
    /** Position when the player last reported an event (e.g. a seek), so paused UIs update too. */
    val eventPositionMs: Long = 0,
    /** Width / height of the playing video (0 when there's no video on screen). */
    val videoAspect: Float = 0f,
)

/** UI-side handle to [PlaybackService] through a Media3 [MediaController]. */
class PlayerConnection(private val context: Context) {
    private val scope = MainScope()
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _player = MutableStateFlow<Player?>(null)
    /** The connected player, for drawing video. Null while disconnected. */
    val player: StateFlow<Player?> = _player.asStateFlow()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        scope.launch {
            val c = runCatching { f.await() }
                .onFailure { android.util.Log.w("PlayerConnection", "Could not connect to playback", it) }
                .getOrNull() ?: run { future = null; return@launch }
            controller = c
            _player.value = c
            c.addListener(listener)
            publish()
        }
    }

    fun disconnect() {
        // Nothing can show the video once the app is in the background.
        setVideoEnabled(false)
        _player.value = null
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0
    val bufferedMs: Long get() = controller?.bufferedPosition ?: 0

    fun play(tracks: List<TrackEntity>, start: TrackEntity? = null, shuffle: Boolean = false, source: String? = null) {
        val c = controller ?: return
        val playable = tracks.filter { it.isPlayable }
        if (playable.isEmpty()) return
        val startIndex = when {
            start != null -> playable.indexOfFirst { it.videoId == start.videoId }.coerceAtLeast(0)
            shuffle -> playable.indices.random()
            else -> 0
        }
        c.shuffleModeEnabled = shuffle
        c.playlistMetadata = MediaMetadata.Builder().setTitle(source).build()
        c.setMediaItems(playable.map { it.toRequestItem() }, startIndex, 0)
        c.prepare()
        c.play()
    }

    fun playNext(track: TrackEntity) {
        val c = controller ?: return
        if (!track.isPlayable) return
        if (c.mediaItemCount == 0) return play(listOf(track))
        c.addMediaItem(c.currentMediaItemIndex + 1, track.toRequestItem())
    }

    fun addToQueue(track: TrackEntity) {
        val c = controller ?: return
        if (!track.isPlayable) return
        if (c.mediaItemCount == 0) return play(listOf(track))
        c.addMediaItem(track.toRequestItem())
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.playbackState == Player.STATE_ENDED) {
            c.seekToDefaultPosition(0)
            c.play()
        } else if (c.playWhenReady) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() { controller?.seekToNext() }

    /** Restarts the song if more than a few seconds in, like every music app. */
    fun previous() { controller?.seekToPrevious() }

    fun seekTo(ms: Long) { controller?.seekTo(ms) }

    /** Decode the video track only while it's on screen; audio-only otherwise (saves battery). */
    fun setVideoEnabled(enabled: Boolean) {
        val c = controller ?: return
        // Always send it: the controller's copy of these parameters can lag behind the player's.
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !enabled)
            .build()
    }

    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun skipTo(index: Int) {
        controller?.let {
            it.seekToDefaultPosition(index)
            it.play()
        }
    }

    /**
     * Removes a queue item. Done on the player side: a controller-side removal makes Media3 show
     * a guessed timeline first, which with shuffle on has the wrong order and makes the queue flicker.
     */
    fun removeAt(index: Int) {
        controller?.sendCustomCommand(
            SessionCommand(PlaybackService.CMD_REMOVE, Bundle.EMPTY),
            Bundle().apply { putInt(PlaybackService.KEY_INDEX, index) },
        )
    }

    /**
     * Applies a reordered "Up next". [playOrder] lists queue indices in the order they should
     * play. Without shuffle that's a plain move; with shuffle the shuffle order is replaced.
     */
    fun reorder(playOrder: List<Int>, movedIndex: Int, newPosition: Int) {
        val c = controller ?: return
        if (!c.shuffleModeEnabled) {
            c.moveMediaItem(movedIndex, newPosition)
        } else {
            c.sendCustomCommand(
                SessionCommand(PlaybackService.CMD_SET_PLAY_ORDER, Bundle.EMPTY),
                Bundle().apply { putIntArray(PlaybackService.KEY_ORDER, playOrder.toIntArray()) },
            )
        }
    }

    private fun publish() {
        val c = controller ?: return
        val item = c.currentMediaItem
        _state.value = PlayerUiState(
            current = item?.let {
                NowPlaying(
                    mediaId = it.mediaId,
                    title = it.mediaMetadata.title?.toString().orEmpty(),
                    artist = it.mediaMetadata.artist?.toString().orEmpty(),
                    artworkUri = it.mediaMetadata.artworkUri,
                )
            },
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            durationMs = c.duration.takeIf { it > 0 }
                ?: item?.mediaMetadata?.durationMs ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = playOrder(c),
            queuePosition = playOrderPosition(c),
            sourceName = c.playlistMetadata.title?.toString(),
            hasNext = c.hasNextMediaItem(),
            eventPositionMs = c.currentPosition,
            videoAspect = c.videoSize.let { v ->
                if (v.height > 0 && v.width > 0) v.width * v.pixelWidthHeightRatio / v.height else 0f
            },
        )
    }

    private fun playOrderIndices(c: Player): List<Int> {
        val timeline = c.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val out = ArrayList<Int>(timeline.windowCount)
        var i = timeline.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < timeline.windowCount) {
            out += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    private fun playOrder(c: Player): List<QueueEntry> = playOrderIndices(c).map { i ->
        val m = c.getMediaItemAt(i)
        QueueEntry(
            uid = m.queueUid ?: "$i:${m.mediaId}",
            index = i,
            mediaId = m.mediaId,
            title = m.mediaMetadata.title?.toString().orEmpty(),
            artist = m.mediaMetadata.artist?.toString().orEmpty(),
            artworkUri = m.mediaMetadata.artworkUri,
        )
    }

    private fun playOrderPosition(c: Player): Int =
        playOrderIndices(c).indexOf(c.currentMediaItemIndex).coerceAtLeast(0)
}
