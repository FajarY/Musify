package com.cryothink.musify.playback

import android.content.Context
import androidx.media3.common.Player

data class SavedQueue(
    val ids: List<String>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
    val sourceName: String?,
)

/** Remembers the queue so the last song is still there after the app or phone restarts. */
class QueueStore(context: Context) {
    private val prefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    fun save(q: SavedQueue) {
        prefs.edit()
            .putString("ids", q.ids.joinToString(","))
            .putInt("index", q.index)
            .putLong("position", q.positionMs)
            .putBoolean("shuffle", q.shuffle)
            .putInt("repeat", q.repeatMode)
            .putString("source", q.sourceName)
            .apply()
    }

    fun savePosition(index: Int, positionMs: Long) {
        prefs.edit().putInt("index", index).putLong("position", positionMs).apply()
    }

    fun load(): SavedQueue? {
        val ids = prefs.getString("ids", null)?.split(',')?.filter { it.isNotBlank() }.orEmpty()
        if (ids.isEmpty()) return null
        return SavedQueue(
            ids = ids,
            index = prefs.getInt("index", 0),
            positionMs = prefs.getLong("position", 0),
            shuffle = prefs.getBoolean("shuffle", false),
            repeatMode = prefs.getInt("repeat", Player.REPEAT_MODE_OFF),
            sourceName = prefs.getString("source", null),
        )
    }
}
