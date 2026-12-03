package com.cryothink.musify.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cryothink.musify.AppContainer
import com.cryothink.musify.data.db.PlaylistEntity
import com.cryothink.musify.data.db.PlaylistWithStats
import com.cryothink.musify.data.db.StorageStats
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.data.youtube.PlaylistLink
import com.cryothink.musify.sync.SyncState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AddResult {
    data object Added : AddResult
    data object AlreadyAdded : AddResult
    data class Invalid(val reason: String) : AddResult
}

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.library
    private val sync = container.sync

    val playlists: StateFlow<List<PlaylistWithStats>?> =
        repo.observePlaylists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val allTracks: StateFlow<List<TrackEntity>> =
        repo.observeAllTracks().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncState: StateFlow<SyncState> =
        sync.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SyncState())

    val storage: StateFlow<StorageStats> =
        repo.observeStorage().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StorageStats(0, 0))

    fun playlist(id: String): Flow<PlaylistEntity?> = repo.observePlaylist(id)
    fun playlistTracks(id: String): Flow<List<TrackEntity>> = repo.observePlaylistTracks(id)

    suspend fun addPlaylist(input: String): AddResult {
        return when (val link = PlaylistLink.parse(input)) {
            is PlaylistLink.Result.Invalid -> AddResult.Invalid(link.reason)
            is PlaylistLink.Result.Ok -> {
                if (repo.addPlaylist(link)) {
                    sync.syncPlaylist(link.id)
                    AddResult.Added
                } else {
                    AddResult.AlreadyAdded
                }
            }
        }
    }

    fun syncAll() = sync.syncAll()
    fun syncPlaylist(id: String) = sync.syncPlaylist(id)
    fun cancelSync() = sync.cancel()

    fun retry(track: TrackEntity) {
        viewModelScope.launch {
            repo.retry(track.videoId)
            sync.downloadPending()
        }
    }

    fun deleteAllVideos() {
        viewModelScope.launch { repo.deleteAllVideos() }
    }

    fun removePlaylist(id: String) {
        viewModelScope.launch { repo.removePlaylist(id) }
    }
}
