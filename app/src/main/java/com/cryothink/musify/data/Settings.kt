package com.cryothink.musify.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { SYSTEM("System default"), LIGHT("Light"), DARK("Dark") }

enum class AudioQuality(val label: String, val description: String) {
    HIGH("High", "Best available, usually Opus around 160 kbps"),
    DATA_SAVER("Data saver", "Smallest files, around 50 to 70 kbps"),
}

/** Highest video resolution to download; the best stream at or below it is chosen. */
enum class VideoQuality(val label: String, val maxHeight: Int, val perMinute: String) {
    P144("144p", 144, "about 1 MB per minute"),
    P240("240p", 240, "about 2 MB per minute"),
    P360("360p", 360, "about 3 MB per minute"),
    P480("480p", 480, "about 5 MB per minute"),
    P720("720p", 720, "about 8 MB per minute"),
    P1080("1080p", 1080, "about 15 MB per minute"),
    BEST("Best available", Int.MAX_VALUE, "can be 30+ MB per minute"),
}

/** How a downloaded video is shown in the full player. */
enum class VideoView {
    /** Large and cropped, fading into the background at the top and bottom. */
    IMMERSIVE,

    /** The whole frame, nothing cropped. */
    FULL,
}

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val wifiOnly: Boolean = false,
    val batteryTipDismissed: Boolean = false,
    /** Also download videos when syncing. Off by default: videos use far more space. */
    val downloadVideos: Boolean = false,
    val videoQuality: VideoQuality = VideoQuality.P144,
    /** Full player shows the video (when the song has one) instead of the artwork. */
    val showVideo: Boolean = true,
    val videoView: VideoView = VideoView.IMMERSIVE,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val current: Settings get() = _settings.value

    private fun read() = Settings(
        themeMode = enumOr(prefs.getString("theme", null), ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean("dynamic_color", false),
        audioQuality = enumOr(prefs.getString("quality", null), AudioQuality.HIGH),
        wifiOnly = prefs.getBoolean("wifi_only", false),
        batteryTipDismissed = prefs.getBoolean("battery_tip_dismissed", false),
        downloadVideos = prefs.getBoolean("download_videos", false),
        videoQuality = enumOr(prefs.getString("video_quality", null), VideoQuality.P144),
        showVideo = prefs.getBoolean("show_video", true),
        videoView = enumOr(prefs.getString("video_view", null), VideoView.IMMERSIVE),
    )

    fun update(transform: (Settings) -> Settings) {
        val s = transform(_settings.value)
        prefs.edit()
            .putString("theme", s.themeMode.name)
            .putBoolean("dynamic_color", s.dynamicColor)
            .putString("quality", s.audioQuality.name)
            .putBoolean("wifi_only", s.wifiOnly)
            .putBoolean("battery_tip_dismissed", s.batteryTipDismissed)
            .putBoolean("download_videos", s.downloadVideos)
            .putString("video_quality", s.videoQuality.name)
            .putBoolean("show_video", s.showVideo)
            .putString("video_view", s.videoView.name)
            .apply()
        _settings.value = s
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default
}
