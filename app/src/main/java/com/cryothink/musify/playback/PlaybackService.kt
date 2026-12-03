package com.cryothink.musify.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import android.os.Bundle
import com.google.common.util.concurrent.ListenableFuture
import com.cryothink.musify.MusifyApp
import com.cryothink.musify.R
import com.cryothink.musify.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.random.Random

/**
 * Owns the player. Runs as a `mediaPlayback` foreground service while music plays, which is
 * what keeps audio going with the app closed and the screen off. Media3 provides the media
 * notification, lock-screen and Bluetooth controls, audio focus and headphone-unplug pause.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        /** Sets the shuffled play order (used when reordering the queue while shuffle is on). */
        const val CMD_SET_PLAY_ORDER = "musify.SET_PLAY_ORDER"
        const val KEY_ORDER = "order"

        /** Removes one queue item on the player side (see [PlayerConnection.removeAt]). */
        const val CMD_REMOVE = "musify.REMOVE"
        const val KEY_INDEX = "index"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private lateinit var queueStore: QueueStore
    private var positionSaver: Job? = null
    private var playerListener: PlayerListener? = null

    private val library get() = (application as MusifyApp).container.library

    override fun onCreate() {
        super.onCreate()
        queueStore = QueueStore(this)

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setMediaSourceFactory(AudioVideoSourceFactory(this))
            .build()
        // Video is only decoded while the full player shows it; the UI turns it on and off.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
            .build()
        if (com.cryothink.musify.BuildConfig.DEBUG) player.addAnalyticsListener(androidx.media3.exoplayer.util.EventLogger())
        val listener = PlayerListener(player)
        playerListener = listener
        player.addListener(listener)
        scope.launch { PlaybackEvents.trackChanged.collect { refreshTrack(player, it) } }

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )

        restoreQueue(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        // Keep playing when swiped away from recents; otherwise there's nothing to keep alive.
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.player?.let { saveQueue(it) }
        session?.run {
            player.release()
            release()
        }
        session = null
        scope.cancel()
        super.onDestroy()
    }

    /**
     * A song's files changed (video downloaded or deleted): rebuild its queue entries in place,
     * keeping their ids, the play position and the shuffle order.
     */
    private suspend fun refreshTrack(player: ExoPlayer, videoId: String) {
        val track = library.getTrack(videoId) ?: return
        val indices = (0 until player.mediaItemCount).filter { player.getMediaItemAt(it).mediaId == videoId }
        if (indices.isEmpty()) return
        val order = playOrder(player)
        val currentIndex = player.currentMediaItemIndex
        val position = player.currentPosition
        val listener = playerListener
        listener?.suspendReshuffle = true
        try {
            for (i in indices) {
                val updated = track.toPlayableItem(player.getMediaItemAt(i).queueUid) ?: continue
                player.replaceMediaItem(i, updated)
            }
            if (player.shuffleModeEnabled && order.size == player.mediaItemCount) {
                player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
            }
            if (currentIndex in indices && player.currentMediaItemIndex == currentIndex &&
                kotlin.math.abs(player.currentPosition - position) > 1000
            ) {
                player.seekTo(currentIndex, position)
            }
        } finally {
            listener?.suspendReshuffle = false
            listener?.rememberItems()
        }
    }

    private fun playOrder(player: Player): IntArray {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return IntArray(0)
        val out = ArrayList<Int>()
        var i = timeline.getFirstWindowIndex(player.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < timeline.windowCount) {
            out += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return out.toIntArray()
    }

    /** Builds playable items for requested ones, keeping each request's queue-entry id. */
    private suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val byId = library.getTracks(items.map { it.mediaId }.distinct()).associateBy { it.videoId }
        return items.mapNotNull { request -> byId[request.mediaId]?.toPlayableItem(request.queueUid) }
    }

    private fun restoreQueue(player: ExoPlayer) {
        val saved = queueStore.load() ?: return
        scope.launch {
            val items = resolve(saved.ids.map { MediaItem.Builder().setMediaId(it).build() })
            if (items.isEmpty() || player.mediaItemCount > 0) return@launch
            val index = saved.index.coerceIn(0, items.lastIndex)
            player.shuffleModeEnabled = saved.shuffle
            player.repeatMode = saved.repeatMode
            player.playlistMetadata = MediaMetadata.Builder().setTitle(saved.sourceName).build()
            player.setMediaItems(items, index, saved.positionMs)
            player.prepare()
        }
    }

    private fun saveQueue(player: Player) {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val ended = player.playbackState == Player.STATE_ENDED
        queueStore.save(
            SavedQueue(
                ids = ids,
                // A finished queue comes back ready to play from the top.
                index = if (ended) 0 else player.currentMediaItemIndex,
                positionMs = if (ended) 0 else player.currentPosition,
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                sourceName = player.playlistMetadata.title?.toString(),
            ),
        )
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // Starts from Media3's defaults for this controller (trusted or not), so the
            // notification, lock screen and Bluetooth keep all their controls.
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
            if (controller.packageName == packageName) {
                builder.setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(CMD_SET_PLAY_ORDER, Bundle.EMPTY))
                        .add(SessionCommand(CMD_REMOVE, Bundle.EMPTY))
                        .build(),
                )
            }
            return builder.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_SET_PLAY_ORDER) {
                val player = session.player as ExoPlayer
                val order = args.getIntArray(KEY_ORDER)
                // Only accept a full permutation of the current queue.
                if (order != null && order.sorted() == (0 until player.mediaItemCount).toList()) {
                    player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
            }
            if (customCommand.customAction == CMD_REMOVE) {
                val player = session.player
                val index = args.getInt(KEY_INDEX, -1)
                if (index in 0 until player.mediaItemCount) {
                    player.removeMediaItem(index)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            scope.future { resolve(mediaItems).toMutableList() }

        // System "resume" card (Android 13+) and headset play button when the service isn't running.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
            val saved = queueStore.load() ?: throw UnsupportedOperationException("Nothing to resume")
            val items = resolve(saved.ids.map { MediaItem.Builder().setMediaId(it).build() })
            if (items.isEmpty()) throw UnsupportedOperationException("Nothing to resume")
            MediaItemsWithStartPosition(items, saved.index.coerceIn(0, items.lastIndex), saved.positionMs)
        }
    }

    private inner class PlayerListener(private val player: ExoPlayer) : Player.Listener {
        /** Items as of the last timeline change, compared by identity to spot additions. */
        private var knownItems: List<MediaItem> = emptyList()
        private var applyingOrder = false
        /** Set while entries are swapped for rebuilt copies, which isn't "new songs added". */
        var suspendReshuffle = false

        fun rememberItems() {
            knownItems = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) applyShuffleOrder(newItems = emptySet())
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (applyingOrder || suspendReshuffle || reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
            val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
            val known = Collections.newSetFromMap(IdentityHashMap<MediaItem, Boolean>()).apply { addAll(knownItems) }
            val added = items.indices.filter { items[it] !in known }.toSet()
            knownItems = items
            if (player.shuffleModeEnabled && added.isNotEmpty()) applyShuffleOrder(added)
        }

        /**
         * ExoPlayer's default shuffle can put the current song anywhere in the order, which makes
         * "Up next" look half played. Keep the current song first, then songs queued with "Play
         * next", the rest shuffled, and songs added with "Add to queue" last.
         */
        private fun applyShuffleOrder(newItems: Set<Int>) {
            val count = player.mediaItemCount
            if (count < 2) return
            val current = player.currentMediaItemIndex.coerceIn(0, count - 1)
            val wholeListIsNew = newItems.size >= count - 1
            val playNext = if (wholeListIsNew) emptyList()
            else generateSequence(current + 1) { it + 1 }.takeWhile { it in newItems }.toList()
            val appended = if (wholeListIsNew) emptyList()
            else newItems.filter { it != current && it !in playNext }.sorted()
            val rest = (0 until count).filter { it != current && it !in playNext && it !in appended }.shuffled()
            val order = (listOf(current) + playNext + rest + appended).toIntArray()
            applyingOrder = true
            try {
                player.setShuffleOrder(DefaultShuffleOrder(order, Random.nextLong()))
            } finally {
                applyingOrder = false
            }
        }

        override fun onEvents(p: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                    Player.EVENT_PLAYLIST_METADATA_CHANGED,
                )
            ) {
                saveQueue(p)
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                if (p.isPlaying) startPositionSaver() else {
                    positionSaver?.cancel()
                    if (p.playbackState == Player.STATE_ENDED) queueStore.savePosition(0, 0)
                    else queueStore.savePosition(p.currentMediaItemIndex, p.currentPosition)
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // A missing/corrupt file shouldn't stop the whole queue.
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        private fun startPositionSaver() {
            positionSaver?.cancel()
            positionSaver = scope.launch {
                while (isActive) {
                    delay(15_000)
                    queueStore.savePosition(player.currentMediaItemIndex, player.currentPosition)
                }
            }
        }
    }
}
