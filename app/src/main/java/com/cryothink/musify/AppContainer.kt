package com.cryothink.musify

import android.content.Context
import com.cryothink.musify.data.LibraryRepository
import com.cryothink.musify.data.SettingsStore
import com.cryothink.musify.data.db.MusifyDatabase
import com.cryothink.musify.data.youtube.NewPipeHttp
import com.cryothink.musify.data.youtube.YouTubeMusicMetadata
import com.cryothink.musify.data.youtube.YouTubeSource
import com.cryothink.musify.playback.PlayerConnection
import com.cryothink.musify.sync.ArtworkSaver
import com.cryothink.musify.sync.StreamDownloader
import com.cryothink.musify.sync.SyncController
import com.cryothink.musify.sync.VideoController
import com.cryothink.musify.sync.VideoDownloader
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Hand-rolled dependency container: the app is small enough not to need a DI framework. */
class AppContainer(context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val settings = SettingsStore(context)
    val database = MusifyDatabase.create(context)
    val youtube = YouTubeSource(YouTubeMusicMetadata(http))
    val newPipeHttp = NewPipeHttp(http)

    private val musicDir = File(context.filesDir, "music")
    private val artDir = File(context.filesDir, "art")
    private val videoDir = File(context.filesDir, "video")

    val library = LibraryRepository(database, youtube, musicDir, artDir, videoDir)
    val streams = StreamDownloader(http)
    val artwork = ArtworkSaver(http, artDir)
    val sync = SyncController(context, settings)
    val videos = VideoDownloader(library, youtube, streams)
    val videoJobs = VideoController(context, settings)
    val player = PlayerConnection(context)
}
