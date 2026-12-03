package com.cryothink.musify.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cryothink.musify.data.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class SyncState(
    val progress: SyncProgress = SyncProgress(),
    /** A sync is queued but not running, e.g. waiting for Wi-Fi. */
    val waitingForNetwork: Boolean = false,
)

/** Starts and cancels manual syncs. Nothing here runs on a schedule. */
class SyncController(context: Context, private val settings: SettingsStore) {
    private val workManager = WorkManager.getInstance(context)

    val state: Flow<SyncState> = combine(
        SyncTracker.progress,
        workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME),
    ) { progress, infos ->
        val queued = infos.any { it.state == WorkInfo.State.ENQUEUED }
        val running = infos.any { it.state == WorkInfo.State.RUNNING }
        SyncState(progress, waitingForNetwork = queued && !running && !progress.running)
    }

    fun syncAll() = enqueue(emptyList(), refresh = true)
    fun syncPlaylist(id: String) = enqueue(listOf(id), refresh = true)
    fun downloadPending() = enqueue(emptyList(), refresh = false)
    fun cancel() { workManager.cancelUniqueWork(WORK_NAME) }

    private fun enqueue(playlistIds: List<String>, refresh: Boolean) {
        val network = if (settings.current.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setInputData(
                workDataOf(
                    SyncWorker.KEY_PLAYLISTS to playlistIds.toTypedArray(),
                    SyncWorker.KEY_REFRESH to refresh,
                ),
            )
            .addTag(WORK_NAME)
            .build()
        // Requests made while a sync runs are queued behind it rather than dropped.
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    companion object {
        const val WORK_NAME = "musify-sync"
    }
}
