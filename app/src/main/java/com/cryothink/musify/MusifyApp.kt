package com.cryothink.musify

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.cryothink.musify.sync.SyncController
import com.cryothink.musify.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization

class MusifyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // English titles: YouTube otherwise auto-translates some titles for the device language.
        NewPipe.init(container.newPipeHttp, Localization("en", "US"), ContentCountry("US"))
        createChannels()
        resetStaleDownloads()
    }

    /** Songs stuck as "downloading" after the process was killed mid-sync, with nothing to resume them. */
    private fun resetStaleDownloads() {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val infos = WorkManager.getInstance(this@MusifyApp)
                    .getWorkInfosForUniqueWork(SyncController.WORK_NAME).get()
                val active = infos.any {
                    it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED ||
                        it.state == WorkInfo.State.BLOCKED
                }
                if (!active) container.library.resetInterrupted()
            }
        }
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(SyncWorker.CHANNEL_SYNC, "Playlist sync", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress of playlist syncs and downloads"
                setShowBadge(false)
            },
        )
    }
}
