package com.cryothink.musify.sync

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.cryothink.musify.MusifyApp
import com.cryothink.musify.R
import com.cryothink.musify.data.SettingsStore
import com.cryothink.musify.data.youtube.RateLimitedException
import com.cryothink.musify.data.youtube.UnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Downloads videos asked for one song at a time (from the player or a song's menu). */
class VideoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container = (context.applicationContext as MusifyApp).container

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(null)

    override suspend fun doWork(): Result {
        val ids = inputData.getNullableStringArray(KEY_IDS)?.filterNotNull().orEmpty()
        runCatching { setForeground(foregroundInfo(null)) }
            .onFailure { Log.w(TAG, "Could not start in foreground", it) }
        try {
            for (id in ids) {
                val title = container.library.getTrack(id)?.title
                runCatching { setForeground(foregroundInfo(title)) }
                try {
                    container.videos.download(id, container.settings.current.videoQuality)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RateLimitedException) {
                    SyncTracker.message("YouTube is limiting requests. Try the video again later.")
                    break
                } catch (e: UnavailableException) {
                    SyncTracker.message("No video available for ${title ?: "this song"}")
                } catch (e: Exception) {
                    Log.w(TAG, "Video download of $id failed", e)
                    SyncTracker.message("Couldn't download the video for ${title ?: "this song"}")
                } finally {
                    VideoRequests.done(id)
                }
            }
        } finally {
            ids.forEach(VideoRequests::done)
        }
        return Result.success()
    }

    private fun foregroundInfo(title: String?): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, SyncWorker.CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Downloading video")
            .apply { if (title != null) setContentText(title) }
            .setOngoing(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_IDS = "ids"
        const val WORK_NAME = "musify-video"
        private const val TAG = "VideoWorker"
        private const val NOTIFICATION_ID = 43
    }
}

/** Songs whose video was asked for and hasn't finished (including ones waiting for a network). */
object VideoRequests {
    private val _pending = MutableStateFlow<Set<String>>(emptySet())
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    fun add(id: String) = _pending.update { it + id }
    fun done(id: String) = _pending.update { it - id }
    fun clear() { _pending.value = emptySet() }
}

/** Starts and cancels single-song video downloads. */
class VideoController(context: Context, private val settings: SettingsStore) {
    private val workManager = WorkManager.getInstance(context)

    fun download(videoId: String) {
        VideoRequests.add(videoId)
        val network = if (settings.current.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<VideoWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setInputData(workDataOf(VideoWorker.KEY_IDS to arrayOf(videoId)))
            .build()
        workManager.enqueueUniqueWork(VideoWorker.WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun cancelAll() {
        workManager.cancelUniqueWork(VideoWorker.WORK_NAME)
        VideoRequests.clear()
    }
}
