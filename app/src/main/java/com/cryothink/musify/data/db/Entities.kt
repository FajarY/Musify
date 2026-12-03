package com.cryothink.musify.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "playlists")
data class PlaylistEntity(
    /** YouTube playlist id (the `list=` parameter). */
    @PrimaryKey val id: String,
    val url: String,
    val title: String,
    val uploader: String?,
    val thumbnailUrl: String?,
    val addedAt: Long,
    val lastSyncedAt: Long? = null,
    val lastError: String? = null,
)

enum class TrackStatus { PENDING, DOWNLOADING, DOWNLOADED, FAILED, UNAVAILABLE }

@Entity(tableName = "tracks", indices = [Index("status")])
data class TrackEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val originalTitle: String,
    val uploader: String?,
    val durationSec: Long,
    val thumbnailUrl: String?,
    val status: TrackStatus,
    val filePath: String? = null,
    val artworkPath: String? = null,
    val fileSize: Long = 0,
    val format: String? = null,
    val bitrate: Int = 0,
    val error: String? = null,
    val addedAt: Long,
    val downloadedAt: Long? = null,
    /** Downloaded video-only stream, played together with the audio file. Optional. */
    val videoPath: String? = null,
    @ColumnInfo(defaultValue = "0") val videoSize: Long = 0,
    @ColumnInfo(defaultValue = "0") val videoHeight: Int = 0,
) {
    val isPlayable: Boolean get() = status == TrackStatus.DOWNLOADED && filePath != null
    val hasVideo: Boolean get() = videoPath != null
}

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "videoId"],
    indices = [Index("videoId")],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class, parentColumns = ["videoId"], childColumns = ["videoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistTrackRef(
    val playlistId: String,
    val videoId: String,
    val position: Int,
)

data class PlaylistWithStats(
    @Embedded val playlist: PlaylistEntity,
    val trackCount: Int,
    val downloadedCount: Int,
    val totalDurationSec: Long,
    val coverPath: String?,
)

data class StorageStats(val count: Int, val bytes: Long, val videoCount: Int = 0, val videoBytes: Long = 0)
