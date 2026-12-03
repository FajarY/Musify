package com.cryothink.musify.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryothink.musify.data.db.PlaylistWithStats
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.sync.SyncState
import com.cryothink.musify.ui.BackgroundPermissions
import com.cryothink.musify.ui.LibraryViewModel
import com.cryothink.musify.ui.LocalBottomInset
import com.cryothink.musify.ui.LocalContainer
import com.cryothink.musify.ui.LocalSnackbar
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.marquee
import com.cryothink.musify.ui.components.SyncBanner
import com.cryothink.musify.ui.components.TrackActions
import com.cryothink.musify.ui.components.TrackRow
import com.cryothink.musify.ui.components.artModel
import com.cryothink.musify.ui.components.relativeTime
import com.cryothink.musify.ui.components.songCount
import com.cryothink.musify.ui.theme.MusifyTheme

private enum class LibraryTab(val label: String) { PLAYLISTS("Playlists"), SONGS("Songs") }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onAddPlaylist: () -> Unit,
    trackActions: TrackActions,
    playAll: (List<TrackEntity>, TrackEntity?, Boolean) -> Unit,
) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val tracks by vm.allTracks.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val player by container.player.state.collectAsStateWithLifecycle()
    val bottomInset = LocalBottomInset.current

    // Swipe left/right between Playlists and Songs (or tap the chips).
    val pager = rememberPagerState { LibraryTab.entries.size }
    val pagerScope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(LibraryTab.entries[pager.currentPage]) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect {
            tab = LibraryTab.entries[it]
            // Leaving Songs closes the search keyboard.
            if (tab != LibraryTab.SONGS) focusManager.clearFocus()
        }
    }
    // 0 on Playlists, 1 on Songs, in between while swiping.
    val pagePosition by remember {
        derivedStateOf { (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val playlistsState = rememberLazyListState()
    val songsState = rememberLazyListState()

    var batteryOk by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        batteryOk = BackgroundPermissions.isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    val progress = sync.progress

    val names = playlists.orEmpty().associate { it.playlist.id to it.playlist.title }
    val syncVisible = progress.running || sync.waitingForNetwork

    Scaffold(
        modifier = Modifier.padding(bottom = bottomInset),
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                title = {
                    Text("Musify", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                },
                actions = {
                    if (!playlists.isNullOrEmpty()) {
                        IconButton(onClick = vm::syncAll, enabled = !progress.running) {
                            Icon(Icons.Rounded.Sync, contentDescription = "Sync all playlists")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                // Follows the swipe: fully shown on Playlists, gone on Songs.
                visible = pagePosition < 0.98f && !playlists.isNullOrEmpty(),
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(100)),
                modifier = Modifier.graphicsLayer { alpha = 1f - pagePosition },
            ) {
                ExtendedFloatingActionButton(
                    onClick = onAddPlaylist,
                    icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text("Add playlist") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryTab.entries.forEach { t ->
                    FilterChip(
                        selected = tab == t,
                        onClick = {
                            tab = t
                            pagerScope.launch { pager.animateScrollToPage(t.ordinal) }
                        },
                        label = { Text(t.label) },
                        shape = RoundedCornerShape(8.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        border = null,
                    )
                }
            }

            // Syncing is only ever started on purpose (the sync buttons), never by pulling down.
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val listPadding = PaddingValues(top = 4.dp, bottom = padding.calculateBottomPadding() + 88.dp)
                val banners: LazyListScope.(LibraryTab) -> Unit = { page ->
                    if (page == LibraryTab.PLAYLISTS && !batteryOk && !settings.batteryTipDismissed &&
                        !playlists.isNullOrEmpty()
                    ) {
                        item(key = "battery") {
                            BatteryTip(
                                onAllow = { BackgroundPermissions.requestIgnoreBatteryOptimizations(context) },
                                onDismiss = { container.settings.update { it.copy(batteryTipDismissed = true) } },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .animateItem(),
                            )
                        }
                    }
                    if (syncVisible) {
                        item(key = "sync") {
                            SyncBanner(
                                state = sync,
                                wifiOnly = settings.wifiOnly,
                                playlistName = { names[it] },
                                onCancel = vm::cancelSync,
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .animateItem(),
                            )
                        }
                    }
                }

                // Each tab has its own list (and scroll position), side by side.
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    verticalAlignment = Alignment.Top,
                    key = { LibraryTab.entries[it] },
                ) { page ->
                    when (LibraryTab.entries[page]) {
                        LibraryTab.PLAYLISTS -> LazyColumn(
                            state = playlistsState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = listPadding,
                        ) {
                            banners(LibraryTab.PLAYLISTS)
                            val list = playlists
                            when {
                                list == null -> Unit
                                list.isEmpty() -> item(key = "empty") { EmptyLibrary(onAddPlaylist) }
                                else -> items(list, key = { it.playlist.id }) { p ->
                                    PlaylistRow(
                                        stats = p,
                                        sync = sync,
                                        onClick = { onOpenPlaylist(p.playlist.id) },
                                        onSync = { vm.syncPlaylist(p.playlist.id) },
                                        modifier = Modifier.animateItem(),
                                    )
                                }
                            }
                        }
                        LibraryTab.SONGS -> {
                            val filtered = if (query.isBlank()) tracks else tracks.filter {
                                it.title.contains(query, true) || it.artist.contains(query, true)
                            }
                            LazyColumn(
                                state = songsState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = listPadding,
                            ) {
                                banners(LibraryTab.SONGS)
                                item(key = "search") {
                                    SongsHeader(
                                        query = query,
                                        onQuery = { query = it },
                                        playableCount = filtered.count { it.isPlayable },
                                        onShuffle = { playAll(filtered, null, true) },
                                    )
                                }
                                if (tracks.isEmpty()) {
                                    item(key = "nosongs") {
                                        EmptyHint("Songs from your playlists show up here once they're synced.")
                                    }
                                } else if (filtered.isEmpty()) {
                                    item(key = "nomatch") { EmptyHint("No songs match \"$query\"") }
                                }
                                items(filtered, key = { it.videoId }) { t ->
                                    TrackRow(
                                        track = t,
                                        isCurrent = player.current?.mediaId == t.videoId,
                                        isPlaying = player.isPlaying,
                                        downloadProgress = progress.active[t.videoId],
                                        actions = trackActions.copy(onPlay = { playAll(filtered, it, false) }),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
    )
}

@Composable
private fun PlaylistRow(
    stats: PlaylistWithStats,
    sync: SyncState,
    onClick: () -> Unit,
    onSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = stats.playlist
    val progress = sync.progress
    val checking = progress.checkingPlaylistId == p.id
    val incomplete = stats.downloadedCount < stats.trackCount
    val queuedForCheck = progress.running && p.id in progress.playlistIds && progress.checkingPlaylistId != null && !checking &&
        p.lastSyncedAt == null
    // Only playlists that actually have songs in this download (not every incomplete one, e.g.
    // a playlist whose remaining songs failed earlier and aren't part of this sync).
    val downloading = progress.isDownloading && progress.checkingPlaylistId == null &&
        p.id in progress.downloadingPlaylistIds
    val busy = checking || downloading || queuedForCheck

    val (subtitle, isError) = when {
        checking && p.lastSyncedAt == null -> "Fetching playlist…" to false
        checking -> "Checking for changes…" to false
        downloading -> "Downloading · ${stats.downloadedCount} of ${stats.trackCount}" to false
        queuedForCheck -> "Waiting…" to false
        p.lastError != null -> "Sync failed · ${p.lastError}" to true
        p.lastSyncedAt == null -> "Not synced yet" to false
        else -> buildString {
            append(songCount(stats.trackCount))
            if (incomplete) append(" · ${stats.trackCount - stats.downloadedCount} not downloaded")
            else append(" · synced ${relativeTime(p.lastSyncedAt)}")
        } to false
    }

    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            artModel(stats.coverPath, p.thumbnailUrl),
            Modifier.size(64.dp),
            corner = 8.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                p.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
            if (downloading && stats.trackCount > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { stats.downloadedCount / stats.trackCount.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(3.dp),
                    color = MusifyTheme.colors.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (busy) {
                CircularProgressIndicator(
                    Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                IconButton(onClick = onSync, enabled = !progress.running) {
                    Icon(
                        Icons.Rounded.Sync, contentDescription = "Sync ${p.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SongsHeader(query: String, onQuery: (String) -> Unit, playableCount: Int, onShuffle: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        TextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search your library") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, "Clear") }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        )
        if (playableCount > 0) {
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onShuffle) {
                Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Shuffle ${songCount(playableCount)}")
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(96.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.LibraryMusic, null, Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Text("Your library is empty", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add a public YouTube playlist and Musify will download it for offline listening, even with the screen off.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAdd, modifier = Modifier.height(48.dp)) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Add playlist")
        }
    }
}

@Composable
private fun BatteryTip(onAllow: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Rounded.BatteryAlert, null,
                    tint = MusifyTheme.colors.accent,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Keep music playing with the screen off", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (BackgroundPermissions.oem != null) {
                            "Battery savers may stop Musify in the background. Allow it to run without " +
                                "restrictions, then check your phone's own switch under Settings › Background playback."
                        } else {
                            "Battery savers may stop Musify in the background. Allow it to run without restrictions."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(Modifier.align(Alignment.End)) {
                TextButton(onClick = onDismiss) { Text("Not now") }
                TextButton(onClick = onAllow) { Text("Allow") }
            }
        }
    }
}
