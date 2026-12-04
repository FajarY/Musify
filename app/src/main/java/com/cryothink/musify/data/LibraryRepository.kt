package com.cryothink.musify.data

import androidx.room.withTransaction
import com.cryothink.musify.data.db.MusifyDatabase
import com.cryothink.musify.data.db.PlaylistEntity
import com.cryothink.musify.data.db.PlaylistTrackRef
import com.cryothink.musify.data.db.PlaylistWithStats
import com.cryothink.musify.data.db.StorageStats
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.data.db.TrackStatus
import com.cryothink.musify.data.youtube.PlaylistLink
import com.cryothink.musify.playback.PlaybackEvents
import com.cryothink.musify.data.youtube.YouTubeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

data class RefreshResult(val playlistTitle: String, val added: Int, val removed: Int)

class LibraryRepository(
    private val db: MusifyDatabase,
    private val youtube: YouTubeSource,
    val musicDir: File,
    val artDir: File,
    val videoDir: File,
) {
    private val playlists = db.playlists()
    private val tracks = db.tracks()
    private val refs = db.refs()

    fun observePlaylists(): Flow<List<PlaylistWithStats>> = playlists.observeAll()
    fun observePlaylist(id: String): Flow<PlaylistEntity?> = playlists.observe(id)
    fun observePlaylistTracks(id: String): Flow<List<TrackEntity>> = tracks.observeForPlaylist(id)
    fun observeAllTracks(): Flow<List<TrackEntity>> = tracks.observeAll()
    fun observeStorage(): Flow<StorageStats> = tracks.observeStorage()
    fun observeTrack(id: String): Flow<TrackEntity?> = tracks.observe(id)

    /** Deletes one song's video; the audio stays. */
    suspend fun deleteVideo(id: String) = withContext(Dispatchers.IO) {
        val t = tracks.get(id) ?: return@withContext
        t.videoPath?.let { File(it).delete() }
        videoDir.listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
        tracks.clearVideo(id)
        PlaybackEvents.trackChanged(id)
    }

    /** Deletes every downloaded video; all audio stays. */
    suspend fun deleteAllVideos() = withContext(Dispatchers.IO) {
        val withVideo = tracks.withVideo()
        withVideo.forEach { t ->
            t.videoPath?.let { File(it).delete() }
            tracks.clearVideo(t.videoId)
        }
        videoDir.listFiles()?.forEach { it.delete() }
        withVideo.forEach { PlaybackEvents.trackChanged(it.videoId) }
    }

    suspend fun playlistIds(): List<String> = playlists.allIds()
    suspend fun getPlaylist(id: String) = playlists.get(id)
    suspend fun getTrack(id: String) = tracks.get(id)
    suspend fun getTracks(ids: List<String>): List<TrackEntity> {
        val byId = ids.chunked(500).flatMap { tracks.getByIds(it) }.associateBy { it.videoId }
        return ids.mapNotNull { byId[it] }
    }

    /** Returns false if the playlist is already in the library. */
    suspend fun addPlaylist(link: PlaylistLink.Result.Ok): Boolean {
        val inserted = playlists.insert(
            PlaylistEntity(
                id = link.id,
                url = link.url,
                title = "New playlist",
                uploader = null,
                thumbnailUrl = null,
                addedAt = System.currentTimeMillis(),
            ),
        )
        return inserted != -1L
    }

    suspend fun removePlaylist(id: String) {
        playlists.delete(id) // refs cascade
        deleteOrphans()
    }

    /**
     * Pulls the playlist from YouTube and makes the library match it: new videos are queued
     * for download, videos no longer in the playlist are removed (and their files deleted
     * when no other playlist still has them).
     */
    suspend fun refreshPlaylist(id: String): RefreshResult? {
        val remote = youtube.fetchPlaylist(id)
        val now = System.currentTimeMillis()
        var added = 0
        var removed = 0
        val renamed = mutableListOf<String>()

        val stillExists = db.withTransaction {
            val existing = playlists.get(id) ?: return@withTransaction false
            val before = refs.videoIds(id).toSet()
            val remoteIds = remote.tracks.map { it.videoId }

            val existingTracks = remoteIds.chunked(500).flatMap { tracks.getByIds(it) }.associateBy { it.videoId }
            val known = existingTracks.keys
            // Songs already in the library take YouTube Music's title and artist too (this also
            // fixes names from older versions, which guessed them from the video title).
            for (t in remote.tracks) {
                val current = existingTracks[t.videoId] ?: continue
                if (t.fromMusic && (current.title != t.title || current.artist != t.artist)) {
                    tracks.updateNames(t.videoId, t.title, t.artist)
                    renamed += t.videoId
                }
            }
            val newTracks = remote.tracks.filter { it.videoId !in known }.mapIndexed { i, t ->
                TrackEntity(
                    videoId = t.videoId,
                    title = t.title,
                    artist = t.artist,
                    originalTitle = t.videoTitle,
                    uploader = t.uploader,
                    durationSec = t.durationSec,
                    thumbnailUrl = t.thumbnailUrl,
                    status = TrackStatus.PENDING,
                    // Keep playlist order for songs that arrive in the same sync.
                    addedAt = now + i,
                )
            }
            tracks.insertAll(newTracks)

            refs.clear(id)
            refs.insertAll(remoteIds.mapIndexed { pos, vid -> PlaylistTrackRef(id, vid, pos) })

            val remoteSet = remoteIds.toSet()
            added = remoteIds.count { it !in before }
            removed = before.count { it !in remoteSet }

            playlists.update(
                existing.copy(
                    title = remote.title.ifBlank { existing.title },
                    uploader = remote.uploader,
                    thumbnailUrl = remote.thumbnailUrl,
                    lastSyncedAt = now,
                    lastError = null,
                ),
            )
            true
        }
        if (!stillExists) return null
        // Songs in the play queue pick up their new names right away.
        renamed.forEach(PlaybackEvents::trackChanged)
        deleteOrphans()
        return RefreshResult(remote.title, added, removed)
    }

    suspend fun setPlaylistError(id: String, message: String) {
        val p = playlists.get(id) ?: return
        playlists.update(p.copy(lastError = message))
    }

    /** Songs still to download: in [playlistIds] only, or everywhere when it's empty. */
    suspend fun downloadQueue(playlistIds: List<String> = emptyList()): List<TrackEntity> =
        if (playlistIds.isEmpty()) tracks.downloadQueue() else tracks.downloadQueueFor(playlistIds)

    suspend fun tracksMissingVideo(playlistIds: List<String>): List<TrackEntity> =
        if (playlistIds.isEmpty()) tracks.missingVideo() else tracks.missingVideoFor(playlistIds)

    /** Playlists that contain any of these songs. */
    suspend fun playlistsContaining(videoIds: List<String>): Set<String> =
        videoIds.chunked(500).flatMap { refs.playlistsContaining(it) }.toSet()
    suspend fun resetInterrupted() = tracks.resetInterrupted()
    suspend fun resetUnavailable() = tracks.resetUnavailable()
    suspend fun setStatus(id: String, status: TrackStatus, error: String? = null) =
        tracks.setStatus(id, status, error)
    suspend fun updateTrack(track: TrackEntity) = tracks.update(track)

    suspend fun retry(id: String) = tracks.setStatus(id, TrackStatus.PENDING, null)

    /** Deletes tracks (rows + files) that are no longer part of any playlist. */
    suspend fun deleteOrphans(): Int = withContext(Dispatchers.IO) {
        val orphans = tracks.orphans()
        if (orphans.isEmpty()) return@withContext 0
        orphans.forEach { t ->
            t.filePath?.let { File(it).delete() }
            t.artworkPath?.let { File(it).delete() }
            t.videoPath?.let { File(it).delete() }
            musicDir.listFiles { f -> f.name.startsWith(t.videoId + ".") }?.forEach { it.delete() }
            videoDir.listFiles { f -> f.name.startsWith(t.videoId + ".") }?.forEach { it.delete() }
        }
        orphans.map { it.videoId }.chunked(500).forEach { tracks.delete(it) }
        orphans.size
    }
}
