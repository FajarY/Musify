package com.cryothink.musify.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query(
        """
        SELECT p.*,
            COUNT(r.videoId) AS trackCount,
            COALESCE(SUM(CASE WHEN t.status = 'DOWNLOADED' THEN 1 ELSE 0 END), 0) AS downloadedCount,
            COALESCE(SUM(t.durationSec), 0) AS totalDurationSec,
            (SELECT t2.artworkPath FROM playlist_tracks r2
                JOIN tracks t2 ON t2.videoId = r2.videoId
                WHERE r2.playlistId = p.id AND t2.artworkPath IS NOT NULL
                ORDER BY r2.position LIMIT 1) AS coverPath
        FROM playlists p
        LEFT JOIN playlist_tracks r ON r.playlistId = p.id
        LEFT JOIN tracks t ON t.videoId = r.videoId
        GROUP BY p.id
        ORDER BY p.addedAt
        """
    )
    fun observeAll(): Flow<List<PlaylistWithStats>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: String): PlaylistEntity?

    @Query("SELECT id FROM playlists ORDER BY addedAt")
    suspend fun allIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(playlist: PlaylistEntity): Long

    @Update
    suspend fun update(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TrackDao {
    @Query(
        """
        SELECT t.* FROM tracks t JOIN playlist_tracks r ON r.videoId = t.videoId
        WHERE r.playlistId = :playlistId ORDER BY r.position
        """
    )
    fun observeForPlaylist(playlistId: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC, title COLLATE NOCASE")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE videoId IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<TrackEntity>

    @Query("UPDATE tracks SET title = :title, artist = :artist WHERE videoId = :videoId")
    suspend fun updateNames(videoId: String, title: String, artist: String)

    @Query("SELECT * FROM tracks WHERE videoId = :id")
    suspend fun get(id: String): TrackEntity?

    /** Everything that still needs a download attempt, in the order the songs were added. */
    @Query(
        """
        SELECT t.* FROM tracks t
        WHERE t.status IN ('PENDING', 'FAILED', 'DOWNLOADING')
        ORDER BY t.addedAt,
            (SELECT MIN(r.position) FROM playlist_tracks r WHERE r.videoId = t.videoId)
        """
    )
    suspend fun downloadQueue(): List<TrackEntity>

    /** Like [downloadQueue], but only songs in the given playlists. */
    @Query(
        """
        SELECT t.* FROM tracks t
        WHERE t.status IN ('PENDING', 'FAILED', 'DOWNLOADING')
            AND t.videoId IN (SELECT videoId FROM playlist_tracks WHERE playlistId IN (:playlistIds))
        ORDER BY t.addedAt,
            (SELECT MIN(r.position) FROM playlist_tracks r WHERE r.videoId = t.videoId)
        """
    )
    suspend fun downloadQueueFor(playlistIds: List<String>): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks WHERE status = 'DOWNLOADED' AND videoPath IS NULL
            AND videoId IN (SELECT videoId FROM playlist_tracks WHERE playlistId IN (:playlistIds))
        ORDER BY addedAt
        """
    )
    suspend fun missingVideoFor(playlistIds: List<String>): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE videoId NOT IN (SELECT videoId FROM playlist_tracks)")
    suspend fun orphans(): List<TrackEntity>

    @Query(
        """
        SELECT
            SUM(CASE WHEN status = 'DOWNLOADED' THEN 1 ELSE 0 END) AS count,
            COALESCE(SUM(CASE WHEN status = 'DOWNLOADED' THEN fileSize ELSE 0 END), 0) AS bytes,
            SUM(CASE WHEN videoPath IS NOT NULL THEN 1 ELSE 0 END) AS videoCount,
            COALESCE(SUM(CASE WHEN videoPath IS NOT NULL THEN videoSize ELSE 0 END), 0) AS videoBytes
        FROM tracks
        """
    )
    fun observeStorage(): Flow<StorageStats>

    @Query("SELECT * FROM tracks WHERE videoId = :id")
    fun observe(id: String): Flow<TrackEntity?>

    /** Downloaded songs that don't have their video yet, in the order they were added. */
    @Query("SELECT * FROM tracks WHERE status = 'DOWNLOADED' AND videoPath IS NULL ORDER BY addedAt")
    suspend fun missingVideo(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE videoPath IS NOT NULL")
    suspend fun withVideo(): List<TrackEntity>

    @Query("UPDATE tracks SET videoPath = NULL, videoSize = 0, videoHeight = 0 WHERE videoId = :id")
    suspend fun clearVideo(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(tracks: List<TrackEntity>)

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE tracks SET status = :status, error = :error WHERE videoId = :id")
    suspend fun setStatus(id: String, status: TrackStatus, error: String? = null)

    @Query("UPDATE tracks SET status = 'PENDING', error = NULL WHERE status = 'DOWNLOADING'")
    suspend fun resetInterrupted()

    @Query("UPDATE tracks SET status = 'PENDING', error = NULL WHERE status = 'UNAVAILABLE'")
    suspend fun resetUnavailable()

    @Query("DELETE FROM tracks WHERE videoId IN (:ids)")
    suspend fun delete(ids: List<String>)
}

@Dao
interface PlaylistTrackDao {
    @Query("SELECT videoId FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun videoIds(playlistId: String): List<String>

    @Query("SELECT DISTINCT playlistId FROM playlist_tracks WHERE videoId IN (:videoIds)")
    suspend fun playlistsContaining(videoIds: List<String>): List<String>

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clear(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(refs: List<PlaylistTrackRef>)
}
