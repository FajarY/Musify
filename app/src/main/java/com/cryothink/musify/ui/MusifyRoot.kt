package com.cryothink.musify.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.cryothink.musify.AppContainer
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.sync.SyncTracker
import com.cryothink.musify.ui.components.TrackActions
import com.cryothink.musify.ui.library.AddPlaylistScreen
import android.net.Uri
import com.cryothink.musify.ui.library.LibraryScreen
import com.cryothink.musify.ui.player.FullPlayer
import com.cryothink.musify.ui.player.MiniPlayer
import com.cryothink.musify.ui.player.MiniPlayerHeight
import com.cryothink.musify.ui.playlist.PlaylistScreen
import com.cryothink.musify.ui.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.collectAsState

@Composable
fun MusifyRoot(
    container: AppContainer,
    dark: Boolean,
    openPlayerRequest: MutableState<Boolean>,
    sharedText: MutableState<String?>,
) {
    val vm: LibraryViewModel = viewModel { LibraryViewModel(container) }
    val nav = rememberNavController()
    val player = container.player
    val playerState by player.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var expanded by rememberSaveable { mutableStateOf(false) }
    // 0 = full player open, 1 = closed. Driven by animations and by dragging the mini/full player.
    val sheet = remember { Animatable(if (expanded) 0f else 1f) }
    // Critically damped and fairly stiff: no bounce and no long slow tail at the end.
    val sheetSpec = spring<Float>(dampingRatio = 1f, stiffness = 650f, visibilityThreshold = 0.002f)
    fun openPlayer(open: Boolean, velocity: Float = 0f) {
        expanded = open
        scope.launch { sheet.animateTo(if (open) 0f else 1f, sheetSpec, velocity) }
    }
    fun dragPlayer(fraction: Float) {
        scope.launch { sheet.snapTo((sheet.value + fraction).coerceIn(0f, 1f)) }
    }
    fun settlePlayer(velocity: Float) {
        // A short drag in either direction is enough; a flick always wins.
        val open = when {
            velocity < -0.8f -> true
            velocity > 0.8f -> false
            expanded -> sheet.value < 0.1f
            else -> sheet.value < 0.9f
        }
        openPlayer(open, velocity)
    }
    val hasMedia = playerState.current != null

    // Video: on whenever the playing song has a downloaded video and Video mode is chosen, as long
    // as the app is open (the mini player or the full player shows it). Off otherwise, so
    // background and screen-off playback stay audio-only.
    val appSettings by container.settings.settings.collectAsStateWithLifecycle()
    val currentId = playerState.current?.mediaId
    val currentTrack by remember(currentId) {
        currentId?.let { container.library.observeTrack(it) } ?: flowOf(null)
    }.collectAsState(initial = null)
    val videoPlayer by player.player.collectAsStateWithLifecycle()
    val videoOn = currentTrack?.hasVideo == true && currentTrack?.videoId == currentId &&
        appSettings.showVideo && videoPlayer != null
    LaunchedEffect(videoOn, videoPlayer) { player.setVideoEnabled(videoOn) }

    LaunchedEffect(Unit) { SyncTracker.messages.collect { snackbar.showSnackbar(it) } }

    // Notification tapped -> open the full player.
    LaunchedEffect(openPlayerRequest.value, hasMedia) {
        if (openPlayerRequest.value && hasMedia) {
            openPlayer(true)
            openPlayerRequest.value = false
        }
    }
    // Playlist link shared from the YouTube app.
    LaunchedEffect(sharedText.value) {
        sharedText.value?.let {
            if (expanded) openPlayer(false)
            nav.navigate("add?text=${Uri.encode(it)}") { launchSingleTop = true }
            sharedText.value = null
        }
    }
    LaunchedEffect(hasMedia) { if (!hasMedia && expanded) openPlayer(false) }

    RequestNotificationPermission()

    // Tapping a song opens the full player, like YouTube Music. On the very first play the
    // player has no media yet, so wait for it before opening.
    var openWhenReady by remember { mutableStateOf(false) }
    LaunchedEffect(openWhenReady, hasMedia) {
        if (openWhenReady && hasMedia) {
            openWhenReady = false
            openPlayer(true)
        }
    }

    val trackActions = remember(vm) {
        TrackActions(
            onPlay = {},
            onPlayNext = {
                player.playNext(it)
                scope.launch { snackbar.showSnackbar("Playing next: ${it.title}") }
            },
            onAddToQueue = {
                player.addToQueue(it)
                scope.launch { snackbar.showSnackbar("Added to queue") }
            },
            onRetry = vm::retry,
            onDownloadVideo = {
                container.videoJobs.download(it.videoId)
                scope.launch {
                    snackbar.showSnackbar("Downloading video (${container.settings.current.videoQuality.label})")
                }
            },
            onDeleteVideo = {
                scope.launch {
                    container.library.deleteVideo(it.videoId)
                    snackbar.showSnackbar("Video deleted")
                }
            },
        )
    }
    val playAll: (List<TrackEntity>, TrackEntity?, Boolean, String?) -> Unit = { tracks, start, shuffle, source ->
        if (tracks.any { it.isPlayable }) {
            player.play(tracks, start, shuffle, source)
            if (hasMedia) openPlayer(true) else openWhenReady = true
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val sheetVisible by remember { derivedStateOf { sheet.value < 0.999f } }
        CompositionLocalProvider(
            LocalContainer provides container,
            LocalBottomInset provides if (hasMedia) MiniPlayerHeight else 0.dp,
            LocalSnackbar provides snackbar,
        ) {
            NavHost(
                navController = nav,
                startDestination = "library",
                // Shared-axis style: the new screen slides in a little while the old one fades out.
                enterTransition = { slideInHorizontally(tween(300)) { it / 10 } + fadeIn(tween(250, 60)) },
                exitTransition = { slideOutHorizontally(tween(300)) { -it / 10 } + fadeOut(tween(120)) },
                popEnterTransition = { slideInHorizontally(tween(300)) { -it / 10 } + fadeIn(tween(250, 60)) },
                popExitTransition = { slideOutHorizontally(tween(300)) { it / 10 } + fadeOut(tween(120)) },
            ) {
                composable("library") {
                    LibraryScreen(
                        vm = vm,
                        onOpenPlaylist = { nav.navigate("playlist/$it") },
                        onOpenSettings = { nav.navigate("settings") },
                        onAddPlaylist = { nav.navigate("add") { launchSingleTop = true } },
                        trackActions = trackActions,
                        playAll = { tracks, start, shuffle -> playAll(tracks, start, shuffle, "All songs") },
                    )
                }
                composable(
                    "playlist/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { entry ->
                    PlaylistScreen(
                        id = entry.arguments?.getString("id").orEmpty(),
                        vm = vm,
                        onBack = { nav.popBackStack() },
                        trackActions = trackActions,
                        playAll = playAll,
                    )
                }
                composable("settings") {
                    SettingsScreen(vm = vm, onBack = { nav.popBackStack() })
                }
                composable(
                    "add?text={text}",
                    arguments = listOf(navArgument("text") { type = NavType.StringType; defaultValue = "" }),
                ) { entry ->
                    AddPlaylistScreen(
                        initialText = entry.arguments?.getString("text").orEmpty(),
                        onAdd = vm::addPlaylist,
                        onAdded = { result ->
                            nav.popBackStack()
                            scope.launch {
                                snackbar.showSnackbar(
                                    if (result is AddResult.AlreadyAdded) "That playlist is already in your library"
                                    else "Playlist added. Syncing…",
                                )
                            }
                        },
                        onBack = { nav.popBackStack() },
                    )
                }
            }

            // The mini player stays docked; the full player slides over it.
            AnimatedVisibility(
                visible = hasMedia,
                enter = slideInVertically(tween(250)) { it },
                exit = slideOutVertically(tween(200)) { it },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                MiniPlayer(
                    state = playerState,
                    connection = player,
                    onExpand = { openPlayer(true) },
                    onDrag = { dy -> dragPlayer(dy / heightPx) },
                    onDragEnd = { v -> settlePlayer(v / heightPx) },
                    // Fades out as the full player covers it.
                    modifier = Modifier.graphicsLayer { alpha = sheet.value.coerceIn(0f, 1f) },
                    // Only one view can show the video: the thumbnail while the full player is closed.
                    // The video moves the moment the player starts closing/opening (not when the
                    // animation settles), so the thumbnail never sits on static artwork meanwhile.
                    videoPlayer = if (videoOn && !expanded) videoPlayer else null,
                )
            }

            if (sheetVisible && hasMedia) {
                // Registered after NavHost's own back handling, so Back closes the player first
                // instead of leaving the playlist/settings page underneath it.
                BackHandler(enabled = expanded) { openPlayer(false) }
                Box(Modifier.offset { IntOffset(0, (sheet.value * heightPx).roundToInt()) }) {
                    FullPlayer(
                        state = playerState,
                        connection = player,
                        dark = dark,
                        onCollapse = { openPlayer(false) },
                        onDrag = { dy -> dragPlayer(dy / heightPx) },
                        onDragEnd = { v -> settlePlayer(v / heightPx) },
                        ownsVideo = expanded,
                        track = currentTrack,
                    )
                }
            }
        }
    }

}

@Composable
private fun RequestNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply()
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
