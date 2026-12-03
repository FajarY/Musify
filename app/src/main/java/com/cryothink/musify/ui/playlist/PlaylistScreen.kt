package com.cryothink.musify.ui.playlist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.data.youtube.PlaylistLink
import com.cryothink.musify.data.db.TrackStatus
import com.cryothink.musify.ui.LibraryViewModel
import com.cryothink.musify.ui.LocalBottomInset
import com.cryothink.musify.ui.LocalContainer
import com.cryothink.musify.ui.LocalSnackbar
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.SyncBanner
import com.cryothink.musify.ui.components.TrackActions
import com.cryothink.musify.ui.components.TrackRow
import com.cryothink.musify.ui.components.artModel
import com.cryothink.musify.ui.components.formatBytes
import com.cryothink.musify.ui.components.formatTotalDuration
import com.cryothink.musify.ui.components.rememberArtworkColor
import com.cryothink.musify.ui.components.relativeTime
import com.cryothink.musify.ui.components.songCount
import com.cryothink.musify.ui.theme.isDarkTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    id: String,
    vm: LibraryViewModel,
    onBack: () -> Unit,
    trackActions: TrackActions,
    playAll: (List<TrackEntity>, TrackEntity?, Boolean, String?) -> Unit,
) {
    val container = LocalContainer.current
    val playlist by remember(id) { vm.playlist(id) }.collectAsState(initial = null)
    val tracks by remember(id) { vm.playlistTracks(id) }.collectAsState(initial = null)
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val player by container.player.state.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val bottomInset = LocalBottomInset.current
    val uri = LocalUriHandler.current

    val list = tracks.orEmpty()
    val playable = list.filter { it.isPlayable }
    val title = playlist?.title.orEmpty()
    val cover = list.firstOrNull { it.artworkPath != null }?.artworkPath
    val coverModel = artModel(cover, playlist?.thumbnailUrl)

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    // The bar fills in once the playlist title has scrolled up under it.
    val titleScrollPx = with(density) { 250.dp.toPx() }
    val scrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleScrollPx
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    val dark = isDarkTheme(settings.themeMode)
    val background = MaterialTheme.colorScheme.background
    val tint by rememberArtworkColor(coverModel, background, dark)
    // Same colour as the top of the header gradient, so the bar blends into it.
    val tintTop = tint.copy(alpha = if (dark) 0.55f else 0.45f).compositeOver(background)
    val barColor by animateColorAsState(
        if (scrolled) tintTop else tintTop.copy(alpha = 0f),
        tween(220),
        label = "bar",
    )

    val progress = sync.progress
    val busyHere = progress.checkingPlaylistId == id ||
        ((progress.isDownloading || progress.isDownloadingVideos) && id in progress.downloadingPlaylistIds)

    Scaffold(
        modifier = Modifier.padding(bottom = bottomInset),
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                title = {
                    AnimatedVisibility(scrolled, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        shadowElevation = 0.dp,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open in YouTube Music") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                            onClick = {
                                menuOpen = false
                                runCatching { uri.openUri(PlaylistLink.musicPlaylistUrl(id)) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove from library") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                            onClick = { menuOpen = false; confirmRemove = true },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = barColor),
                // Compact bar: the big header already shows the title.
                expandedHeight = 52.dp,
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                item(key = "header") {
                    // The gradient belongs to the header (it scrolls away with it) and starts
                    // behind the transparent top bar.
                    Column(
                        Modifier.background(Brush.verticalGradient(listOf(tintTop, background))),
                    ) {
                    Spacer(Modifier.height(padding.calculateTopPadding()))
                    Header(
                        title = title,
                        uploader = playlist?.uploader,
                        coverModel = coverModel,
                        meta = buildMeta(list, playlist?.lastSyncedAt),
                        canPlay = playable.isNotEmpty(),
                        syncing = busyHere,
                        onPlay = { playAll(playable, null, false, title) },
                        onShuffle = { playAll(playable, null, true, title) },
                        onSync = { vm.syncPlaylist(id) },
                        syncEnabled = !progress.running,
                    )
                    }
                }
                if (busyHere || (sync.waitingForNetwork)) {
                    item(key = "sync") {
                        SyncBanner(
                            state = sync,
                            wifiOnly = settings.wifiOnly,
                            playlistName = { if (it == id) title else null },
                            onCancel = vm::cancelSync,
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .animateItem(),
                        )
                    }
                }
                playlist?.lastError?.let { err ->
                    if (!busyHere) {
                        item(key = "error") {
                            Row(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Last sync failed: $err",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
                if (tracks != null && list.isEmpty() && !busyHere) {
                    item(key = "empty") {
                        Text(
                            if (playlist?.lastSyncedAt == null) "Tap sync to fetch this playlist."
                            else "This playlist is empty on YouTube.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                        )
                    }
                }
                items(list, key = { it.videoId }) { t ->
                    TrackRow(
                        track = t,
                        isCurrent = player.current?.mediaId == t.videoId,
                        isPlaying = player.isPlaying,
                        downloadProgress = progress.active[t.videoId],
                        actions = trackActions.copy(onPlay = { playAll(playable, it, false, title) }),
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove playlist?") },
            text = {
                Text("\"$title\" will be removed from Musify, and its downloaded songs deleted unless another playlist has them. The playlist on YouTube isn't affected.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    vm.removePlaylist(id)
                    onBack()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

private fun buildMeta(tracks: List<TrackEntity>, lastSynced: Long?): String {
    if (tracks.isEmpty()) return if (lastSynced == null) "Not synced yet" else "Synced ${relativeTime(lastSynced)}"
    val downloaded = tracks.filter { it.isPlayable }
    return buildList {
        add(songCount(tracks.size))
        formatTotalDuration(tracks.sumOf { it.durationSec }).takeIf { it.isNotEmpty() }?.let(::add)
        if (downloaded.size < tracks.size) add("${downloaded.size} downloaded")
        else add(formatBytes(downloaded.sumOf { it.fileSize }))
    }.joinToString(" · ")
}

@Composable
private fun Header(
    title: String,
    uploader: String?,
    coverModel: Any?,
    meta: String,
    canPlay: Boolean,
    syncing: Boolean,
    syncEnabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onSync: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            coverModel,
            Modifier.size(220.dp),
            corner = 12.dp,
            iconSize = 64.dp,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!uploader.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(uploader, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(
                onClick = onSync,
                enabled = syncEnabled && !syncing,
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Rounded.Sync, "Sync playlist") }
            FilledIconButton(
                onClick = onPlay,
                enabled = canPlay,
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) { Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(36.dp)) }
            FilledTonalIconButton(
                onClick = onShuffle,
                enabled = canPlay,
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Rounded.Shuffle, "Shuffle") }
        }
        Spacer(Modifier.height(12.dp))
    }
}
