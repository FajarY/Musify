package com.cryothink.musify.sync

import android.Manifest
import android.app.Notification
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cryothink.musify.MusifyApp
import com.cryothink.musify.R
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.data.db.TrackStatus
import com.cryothink.musify.data.youtube.RateLimitedException
import com.cryothink.musify.data.youtube.UnavailableException
import com.cryothink.musify.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * One manual sync job: refreshes the requested playlists from YouTube, then downloads every
 * song that isn't on the device yet. Runs as a foreground service so it keeps going with the
 * app closed or the screen off.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container = (context.applicationContext as MusifyApp).container
    private val repo = container.library
    private var lastNotify = 0L
    private var notifyText = "Preparing…"

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("Preparing…", 0, 0)

    override suspend fun doWork(): Result {
        val requested = inputData.getNullableStringArray(KEY_PLAYLISTS)?.filterNotNull().orEmpty()
        val refresh = inputData.getBoolean(KEY_REFRESH, true)

        runCatching { setForeground(foregroundInfo("Preparing…", 0, 0)) }
            .onFailure { Log.w(TAG, "Could not start sync in foreground", it) }

        val playlistIds = if (requested.isEmpty() && refresh) repo.playlistIds() else requested
        SyncTracker.update { SyncProgress(running = true, playlistIds = playlistIds.toSet()) }

        val downloadedCount = AtomicInteger()
        val failedCount = AtomicInteger()
        var rateLimited = false
        var videoCount = 0
        try {
            repo.resetInterrupted()
            // Songs marked unavailable before the YouTube Music fallback existed get one more try.
            val appPrefs = applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)
            if (!appPrefs.getBoolean(KEY_YTM_RETRY_DONE, false)) {
                repo.resetUnavailable()
                appPrefs.edit().putBoolean(KEY_YTM_RETRY_DONE, true).apply()
            }

            if (refresh) {
                for (id in playlistIds) {
                    val name = repo.getPlaylist(id)?.title ?: continue
                    SyncTracker.update { it.copy(checkingPlaylistId = id) }
                    notifyText = "Checking $name"
                    updateNotification(force = true)
                    try {
                        val result = repo.refreshPlaylist(id) ?: continue
                        val parts = buildList {
                            if (result.added > 0) add("${result.added} new")
                            if (result.removed > 0) add("${result.removed} removed")
                        }
                        if (parts.isNotEmpty()) {
                            SyncTracker.message("${result.playlistTitle}: ${parts.joinToString(", ")}")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RateLimitedException) {
                        repo.setPlaylistError(id, e.message!!)
                        rateLimited = true
                        break
                    } catch (e: Exception) {
                        Log.w(TAG, "Refreshing $id failed", e)
                        val msg = friendlyError(e)
                        repo.setPlaylistError(id, msg)
                        SyncTracker.message("Couldn't sync $name: $msg")
                    }
                }
                SyncTracker.update { it.copy(checkingPlaylistId = null) }
            }

            // Syncing a playlist downloads that playlist's songs only; "sync all" covers every
            // playlist; a download-only job (retry) covers everything that's pending.
            val scope = if (refresh) playlistIds else emptyList()
            val queue = if (rateLimited) emptyList() else repo.downloadQueue(scope)
            if (queue.isNotEmpty()) {
                val busyPlaylists = repo.playlistsContaining(queue.map { it.videoId })
                SyncTracker.update { it.copy(totalDownloads = queue.size, downloadingPlaylistIds = busyPlaylists) }
                notifyText = "Downloading"
                updateNotification(force = true)
                try {
                    coroutineScope {
                        val permits = Semaphore(PARALLEL_DOWNLOADS)
                        queue.forEach { track ->
                            launch {
                                permits.withPermit {
                                    if (downloadTrack(track)) downloadedCount.incrementAndGet()
                                    else failedCount.incrementAndGet()
                                    SyncTracker.update {
                                        it.copy(
                                            finishedDownloads = downloadedCount.get(),
                                            failedDownloads = failedCount.get(),
                                            active = it.active - track.videoId,
                                        )
                                    }
                                    updateNotification()
                                }
                            }
                        }
                    }
                } catch (e: RateLimitedException) {
                    rateLimited = true
                }
            }

            // Videos, one at a time, only when the user turned video downloads on.
            val settings = container.settings.current
            val videoQueue = if (rateLimited || !settings.downloadVideos) emptyList() else repo.tracksMissingVideo(scope)
            if (videoQueue.isNotEmpty()) {
                val busyPlaylists = repo.playlistsContaining(videoQueue.map { it.videoId })
                SyncTracker.update {
                    it.copy(
                        totalDownloads = 0, totalVideos = videoQueue.size, finishedVideos = 0,
                        downloadingPlaylistIds = busyPlaylists,
                    )
                }
                for ((i, track) in videoQueue.withIndex()) {
                    SyncTracker.update { it.copy(finishedVideos = i) }
                    notifyText = "Downloading video ${i + 1} of ${videoQueue.size}"
                    updateNotification(force = true)
                    try {
                        if (container.videos.download(track.videoId, settings.videoQuality)) videoCount++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RateLimitedException) {
                        rateLimited = true
                        break
                    } catch (e: Exception) {
                        Log.w(TAG, "Video of ${track.videoId} failed", e)
                    }
                }
            }
        } finally {
            SyncTracker.reset()
        }

        val downloaded = downloadedCount.get()
        val failed = failedCount.get()
        when {
            rateLimited -> {
                SyncTracker.message("YouTube is limiting requests. Try syncing again later.")
                postResult("Sync paused", "YouTube is limiting requests. Try again later.")
            }
            downloaded > 0 || failed > 0 || videoCount > 0 -> {
                val text = buildString {
                    append("$downloaded ${if (downloaded == 1) "song" else "songs"} downloaded")
                    if (failed > 0) append(", $failed failed")
                    if (videoCount > 0) append(", $videoCount ${if (videoCount == 1) "video" else "videos"}")
                }
                SyncTracker.message(text)
                postResult("Sync complete", text)
            }
        }
        return Result.success()
    }

    /** Returns true when the track ended up downloaded. Throws [RateLimitedException] to stop the job. */
    private suspend fun downloadTrack(track: TrackEntity): Boolean {
        val id = track.videoId
        repo.setStatus(id, TrackStatus.DOWNLOADING)
        SyncTracker.update { it.copy(active = it.active + (id to -1f)) }
        try {
            var lastError: Exception? = null
            repeat(MAX_ATTEMPTS) { attempt ->
                try {
                    val quality = container.settings.current.audioQuality
                    val audio = try {
                        container.youtube.resolveAudio(id, quality)
                    } catch (e: UnavailableException) {
                        // Blocked/unavailable on YouTube: try the same song on YouTube Music.
                        val alt = try {
                            container.youtube.findOnYouTubeMusic(track.title, track.artist, track.durationSec, id)
                        } catch (limit: RateLimitedException) {
                            throw limit
                        } catch (_: Exception) {
                            null
                        } ?: throw e
                        Log.i(TAG, "$id unavailable on YouTube; using YouTube Music upload $alt")
                        container.youtube.resolveAudio(alt, quality)
                    }
                    val musicDir = repo.musicDir
                    val target = File(musicDir, "$id.${audio.extension}")
                    val part = File(musicDir, "$id.${audio.itag}.part")
                    musicDir.listFiles { f -> f.name.startsWith("$id.") && f.name.endsWith(".part") && f != part }
                        ?.forEach { it.delete() }

                    val art = track.artworkPath?.let(::File)?.takeIf { it.exists() }
                        ?: runCatching { container.artwork.save(id, track.thumbnailUrl) }.getOrNull()

                    val size = container.streams.download(audio.url, target, part, audio.contentLength) { done, total ->
                        val fraction = if (total > 0) done.toFloat() / total else -1f
                        SyncTracker.update { it.copy(active = it.active + (id to fraction)) }
                        updateNotification()
                    }

                    val current = repo.getTrack(id)
                    if (current == null) {
                        // Removed from its playlist while downloading.
                        target.delete()
                        art?.delete()
                        return false
                    }
                    current.filePath?.takeIf { it != target.path }?.let { File(it).delete() }
                    repo.updateTrack(
                        current.copy(
                            status = TrackStatus.DOWNLOADED,
                            filePath = target.path,
                            artworkPath = art?.path,
                            fileSize = size,
                            format = audio.format,
                            bitrate = audio.bitrate,
                            error = null,
                            downloadedAt = System.currentTimeMillis(),
                            durationSec = current.durationSec.takeIf { it > 0 } ?: audio.durationSec,
                        ),
                    )
                    return true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RateLimitedException) {
                    throw e
                } catch (e: UnavailableException) {
                    repo.setStatus(id, TrackStatus.UNAVAILABLE, e.message)
                    return false
                } catch (e: Exception) {
                    Log.w(TAG, "Download of $id failed (attempt ${attempt + 1})", e)
                    lastError = e
                }
            }
            repo.setStatus(id, TrackStatus.FAILED, friendlyError(lastError))
            return false
        } catch (e: CancellationException) {
            // The coroutine is already cancelled; the reset must still reach the database.
            withContext(NonCancellable) { repo.setStatus(id, TrackStatus.PENDING) }
            throw e
        } catch (e: RateLimitedException) {
            repo.setStatus(id, TrackStatus.PENDING)
            throw e
        }
    }

    private fun friendlyError(e: Throwable?): String = when (e) {
        is UnavailableException -> e.message ?: "Unavailable"
        is StreamForbiddenException -> "YouTube refused the download"
        is java.net.UnknownHostException -> "No internet connection"
        is java.net.SocketTimeoutException -> "Connection timed out"
        is IOException -> e.message ?: "Network error"
        null -> "Unknown error"
        else -> e.message?.take(120) ?: e.javaClass.simpleName
    }

    private suspend fun updateNotification(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 1000) return
        lastNotify = now
        val p = SyncTracker.progress.value
        val text: String
        val max: Int
        val value: Int
        if (p.totalDownloads > 0) {
            val done = p.finishedDownloads + p.failedDownloads
            text = "Downloading ${minOf(done + 1, p.totalDownloads)} of ${p.totalDownloads}"
            max = 1000
            value = (p.overallFraction * 1000).toInt()
        } else {
            text = notifyText
            max = 0
            value = 0
        }
        runCatching { setForeground(foregroundInfo(text, max, value)) }
    }

    private fun foregroundInfo(text: String, max: Int, progress: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Syncing playlists")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(max, progress, max == 0)
            .setContentIntent(openAppIntent())
            .addAction(
                0, "Cancel",
                WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun postResult(title: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(RESULT_NOTIFICATION_ID, notification) }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext, 0,
        Intent(applicationContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val KEY_PLAYLISTS = "playlists"
        const val KEY_REFRESH = "refresh"
        const val CHANNEL_SYNC = "sync"
        private const val KEY_YTM_RETRY_DONE = "ytm_fallback_retry_done"
        private const val TAG = "SyncWorker"
        private const val NOTIFICATION_ID = 41
        private const val RESULT_NOTIFICATION_ID = 42
        private const val PARALLEL_DOWNLOADS = 2
        private const val MAX_ATTEMPTS = 2
    }
}
