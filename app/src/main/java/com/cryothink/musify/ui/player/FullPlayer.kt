package com.cryothink.musify.ui.player

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.media3.common.util.UnstableApi
import androidx.annotation.OptIn
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.compose.ui.util.lerp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryothink.musify.data.VideoView
import com.cryothink.musify.sync.VideoRequests
import com.cryothink.musify.ui.LocalContainer
import com.cryothink.musify.data.db.TrackEntity
import kotlinx.coroutines.flow.flowOf
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.media3.common.Player
import com.cryothink.musify.playback.PlayerConnection
import com.cryothink.musify.playback.PlayerUiState
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.marquee
import com.cryothink.musify.ui.components.formatMs
import com.cryothink.musify.ui.components.rememberArtworkColor
import com.cryothink.musify.ui.theme.MusifyTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@Composable
fun FullPlayer(
    state: PlayerUiState,
    connection: PlayerConnection,
    dark: Boolean,
    onCollapse: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    /**
     * Whether this player draws the video right now. Only one view can show it; while the player
     * is closing, the mini player takes it over and this shows the artwork in the same place.
     */
    ownsVideo: Boolean = true,
    /** The playing song's library entry, loaded by the caller so it's known from the first frame. */
    track: TrackEntity? = null,
) {
    val current = state.current
    val density = LocalDensity.current
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Video state for the song that's playing.
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val videoProgress by container.videos.progress.collectAsStateWithLifecycle()
    val videoPending by VideoRequests.pending.collectAsStateWithLifecycle()
    val videoPlayer by connection.player.collectAsStateWithLifecycle()
    val hasVideo = track?.hasVideo == true && track.videoId == current?.mediaId
    val showingVideo = hasVideo && settings.showVideo && videoPlayer != null
    val immersive = showingVideo && settings.videoView == VideoView.IMMERSIVE
    // Song <-> Video: the video fades in only once a frame is ready, and the artwork stays until
    // then (instead of the video area flashing the artwork placeholder while it loads).
    val presentation = rememberPresentationState(videoPlayer)
    val videoShown = showingVideo && (!ownsVideo || !presentation.coverSurface)
    val videoAlpha by animateFloatAsState(
        if (videoShown) 1f else 0f, tween(if (videoShown) 350 else 250), label = "videoAlpha",
    )
    val videoDownload: Float? = current?.mediaId?.let { id ->
        videoProgress[id] ?: if (id in videoPending) -1f else null
    }

    val background = MaterialTheme.colorScheme.background
    val tint by rememberArtworkColor(current?.artworkUri, background, dark)
    // The big video fades into a plain background, so drop the artwork tint behind it.
    val tintAmount by animateFloatAsState(if (immersive) 0f else 1f, tween(400), label = "tint")
    val position by rememberPosition(connection, current?.mediaId, state.isPlaying, state.eventPositionMs)
    val accent = MusifyTheme.colors.accent
    val onSurface = MaterialTheme.colorScheme.onSurface

    val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val navBottomDp = with(density) { navBottomPx.toDp() }

    // Where the artwork area ends, relative to the top of the player. The big video ends there
    // (plus a little), so its bottom fade lands right where the title starts on any screen height.
    val upNext = remember { UpNextHandle() }
    var dragTarget by remember { mutableStateOf(DragTarget.NONE) }

    val playerCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun relativeBounds(c: LayoutCoordinates): Rect? =
        playerCoords[0]?.takeIf { it.isAttached && c.isAttached }?.localBoundingBoxOf(c, clipBounds = false)
    var artBottom by remember { mutableFloatStateOf(0f) }
    // Where the full-frame video sits (in player coordinates).
    var fullRect by remember { mutableStateOf(Rect.Zero) }
    // 1 = big cropped view, 0 = full frame; animates so the one video surface morphs between them.
    val immersiveAmount by animateFloatAsState(if (immersive) 1f else 0f, tween(350), label = "videoView")
    // Sideways swipe on the artwork/video (skip track); hoisted so the video layer can follow it.
    var swipe by remember { mutableFloatStateOf(0f) }
    val swipeAnim by animateFloatAsState(swipe, label = "swipe")

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onPlaced { playerCoords[0] = it }
            .background(background)
            .background(
                Brush.verticalGradient(
                    0f to tint.copy(alpha = (if (dark) 0.7f else 0.55f) * tintAmount),
                    0.75f to background,
                ),
            )
            // Swallow taps so they don't reach the screen underneath.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        // The video, in either view. One surface for both: the big view (cropped, edge to edge
        // behind the top bar, fading into the background like YouTube Music) and the full frame
        // (rounded, nothing cropped) are the same layer at different bounds, so switching views
        // animates instead of tearing the surface down (which flashed the artwork placeholder).
        if (showingVideo || videoAlpha > 0f) {
            val p = videoPlayer
            if (p != null) {
                val bigHeightPx = if (artBottom > 0f) {
                    artBottom + with(density) { 24.dp.toPx() }
                } else {
                    with(density) { (maxHeight * 0.62f).toPx() }
                }
                val widthPx = constraints.maxWidth.toFloat()
                // Fixed-size fades (not fractions), so they look the same on every screen.
                val topFadeEnd = ((statusTopPx + with(density) { 72.dp.toPx() }) / bigHeightPx).coerceIn(0.05f, 0.4f)
                val bottomFadeStart = (1f - with(density) { 160.dp.toPx() } / bigHeightPx).coerceIn(0.4f, 0.95f)
                val cornerPx = with(density) { 12.dp.toPx() }
                val aspect = state.videoAspect.takeIf { it > 0f } ?: (16f / 9f)
                // The video surface keeps one size (covering the big view) and is only scaled and
                // moved between the views: resizing it every frame reallocates its buffers and
                // stalls the animation.
                val surfaceW: Float
                val surfaceH: Float
                if (widthPx / bigHeightPx > aspect) {
                    surfaceW = widthPx
                    surfaceH = widthPx / aspect
                } else {
                    surfaceH = bigHeightPx
                    surfaceW = bigHeightPx * aspect
                }
                // Visible window: the big view's box, or the full frame's slot.
                Box(
                    Modifier
                        .layout { measurable, _ ->
                            val big = Rect(0f, 0f, widthPx, bigHeightPx)
                            val full = fullRect.takeIf { it.width > 0f } ?: big
                            val r = lerp(full, big, immersiveAmount)
                            val w = r.width.roundToInt().coerceAtLeast(1)
                            val h = r.height.roundToInt().coerceAtLeast(1)
                            val placeable = measurable.measure(Constraints.fixed(w, h))
                            layout(w, h) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
                        }
                        .graphicsLayer {
                            val f = 1f - immersiveAmount
                            translationX = swipeAnim * f
                            alpha = videoAlpha * (1f - (abs(swipeAnim) / (size.width * 1.5f)).coerceIn(0f, 0.6f) * f)
                            shape = RoundedCornerShape(cornerPx * f)
                            clip = true
                        }
                        .background(Color.Black),
                ) {
                    Box(
                        Modifier.layout { measurable, constraints ->
                            val sw = surfaceW.roundToInt()
                            val sh = surfaceH.roundToInt()
                            val placeable = measurable.measure(Constraints.fixed(sw, sh))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                val t = immersiveAmount
                                val big = Rect(0f, 0f, widthPx, bigHeightPx)
                                val full = fullRect.takeIf { it.width > 0f } ?: big
                                val window = lerp(full, big, t)
                                // Big view: centered in its box, natural size. Full view: shrunk
                                // to exactly fill the slot (which has the video's shape).
                                val scale = lerp(full.width / surfaceW, 1f, t)
                                val center = lerp(full.center, big.center, t) - window.topLeft
                                placeable.placeWithLayer(
                                    (center.x - sw / 2f).roundToInt(),
                                    (center.y - sh / 2f).roundToInt(),
                                ) {
                                    scaleX = scale
                                    scaleY = scale
                                }
                            }
                        },
                    ) {
                        if (ownsVideo) {
                            // No placeholder here: the artwork in the middle covers the wait.
                            VideoFrame(p, current?.artworkUri, ContentScale.Fit, Modifier.fillMaxSize(), shutter = {})
                        } else {
                            Artwork(current?.artworkUri, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 64.dp)
                        }
                    }
                    Box(
                        Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = immersiveAmount }
                            .background(
                                Brush.verticalGradient(
                                    0f to background.copy(alpha = 0.85f),
                                    topFadeEnd to background.copy(alpha = 0f),
                                    bottomFadeStart to background.copy(alpha = 0f),
                                    1f to background,
                                ),
                            ),
                    )
                }
            }
        }

        CompositionLocalProvider(LocalContentColor provides onSurface) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(bottom = UpNextPeekHeight + navBottomDp + 28.dp)
                    .padding(horizontal = 24.dp)
                    // Vertical drags on the player: up opens Up next (like YouTube Music); down
                    // closes Up next if it's open, otherwise minimizes the player. The direction
                    // of the first movement decides, for the whole gesture.
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dy ->
                            if (dragTarget == DragTarget.NONE) {
                                dragTarget = if (dy < 0f || !upNext.closed) DragTarget.UP_NEXT else DragTarget.PLAYER
                            }
                            if (dragTarget == DragTarget.UP_NEXT) upNext.drag(dy) else onDrag(dy)
                        },
                        onDragStarted = { dragTarget = DragTarget.NONE },
                        onDragStopped = { v ->
                            if (dragTarget == DragTarget.UP_NEXT) upNext.release(v) else onDragEnd(v)
                            dragTarget = DragTarget.NONE
                        },
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onCollapse, modifier = Modifier.offset(x = (-12).dp)) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Minimize", Modifier.size(32.dp))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (hasVideo) {
                            SongVideoToggle(
                                showVideo = settings.showVideo,
                                onChange = { v -> container.settings.update { it.copy(showVideo = v) } },
                            )
                        } else if (!state.sourceName.isNullOrBlank()) {
                            Text(
                                "PLAYING FROM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                state.sourceName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                modifier = Modifier.marquee(),
                            )
                        }
                    }
                    Box(Modifier.offset(x = 12.dp)) {
                        VideoAction(
                            hasVideo = hasVideo,
                            downloadProgress = videoDownload,
                            showingVideo = showingVideo,
                            videoView = settings.videoView,
                            videoSize = track?.videoSize ?: 0,
                            videoHeight = track?.videoHeight ?: 0,
                            onDownload = {
                                current?.mediaId?.let { id ->
                                    container.videoJobs.download(id)
                                    Toast.makeText(
                                        context,
                                        "Downloading video (${settings.videoQuality.label})",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onCancel = { container.videoJobs.cancelAll() },
                            onToggleView = {
                                container.settings.update {
                                    it.copy(videoView = if (it.videoView == VideoView.FULL) VideoView.IMMERSIVE else VideoView.FULL)
                                }
                            },
                            onDelete = {
                                current?.mediaId?.let { id -> scope.launch { container.library.deleteVideo(id) } }
                            },
                        )
                    }
                }

                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { c -> relativeBounds(c)?.let { artBottom = it.bottom } },
                    contentAlignment = Alignment.Center,
                ) {
                    val side = min(maxWidth, maxHeight - 24.dp)
                    // Swipe sideways anywhere here to skip (artwork or video).
                    val swipeModifier = Modifier.pointerInput(Unit) {
                        val threshold = 72.dp.toPx()
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dx ->
                                change.consume()
                                swipe += dx
                            },
                            onDragEnd = {
                                when {
                                    swipe < -threshold -> connection.next()
                                    swipe > threshold -> connection.previous()
                                }
                                swipe = 0f
                            },
                            onDragCancel = { swipe = 0f },
                        )
                    }
                    val slide = Modifier.graphicsLayer {
                        translationX = swipeAnim
                        alpha = 1f - (abs(swipeAnim) / (size.width * 1.5f)).coerceIn(0f, 0.6f)
                    }
                    val fullAspect = state.videoAspect.takeIf { it > 0f } ?: (16f / 9f)
                    val fullWidth = min(maxWidth, maxHeight * fullAspect)
                    Box(Modifier.fillMaxSize().then(swipeModifier), contentAlignment = Alignment.Center) {
                        if (showingVideo && !immersive) {
                            // Full video view: the whole frame, nothing cropped. The video layer
                            // above draws into this slot.
                            Box(
                                Modifier
                                    .size(fullWidth, fullWidth / fullAspect)
                                    .onGloballyPositioned { c -> relativeBounds(c)?.let { fullRect = it } },
                            )
                        }
                        AnimatedContent(
                            targetState = current?.artworkUri,
                            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(250)) },
                            label = "art",
                            modifier = Modifier
                                .size(side)
                                .then(slide)
                                .graphicsLayer { alpha = 1f - videoAlpha },
                        ) { art ->
                            val artScale by animateFloatAsState(
                                if (state.isPlaying) 1f else 0.94f, tween(300), label = "artScale",
                            )
                            Artwork(
                                art,
                                Modifier
                                    .fillMaxSize()
                                    .scale(artScale),
                                corner = 12.dp,
                                iconSize = 96.dp,
                            )
                        }
                    }
                    if (showingVideo) {
                        // Switch between the big cropped view and the full frame.
                        FilledTonalIconButton(
                            onClick = {
                                container.settings.update {
                                    it.copy(videoView = if (it.videoView == VideoView.FULL) VideoView.IMMERSIVE else VideoView.FULL)
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(36.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                            ),
                        ) {
                            Icon(
                                if (settings.videoView == VideoView.FULL) Icons.Rounded.Fullscreen else Icons.Rounded.FitScreen,
                                contentDescription = if (settings.videoView == VideoView.FULL) "Show big video" else "Show full video",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Title & artist
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        current?.title.orEmpty(),
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        modifier = Modifier.marquee(),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        current?.artist.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.marquee(),
                    )
                }

                Spacer(Modifier.height(20.dp))
                SeekBar(
                    positionMs = position,
                    durationMs = state.durationMs,
                    onSeek = connection::seekTo,
                    onScrub = { scrubMs = it },
                    activeColor = accent,
                    inactiveColor = onSurface.copy(alpha = 0.18f),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        formatMs(scrubMs ?: position),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        formatMs(state.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = connection::toggleShuffle) {
                        Icon(
                            Icons.Rounded.Shuffle, if (state.shuffle) "Shuffle on" else "Shuffle off",
                            tint = if (state.shuffle) accent else onSurface.copy(alpha = 0.7f),
                        )
                    }
                    IconButton(onClick = connection::previous, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(40.dp))
                    }
                    FilledIconButton(
                        onClick = connection::togglePlay,
                        modifier = Modifier.size(76.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        if (state.isBuffering && !state.isPlaying) {
                            CircularProgressIndicator(
                                Modifier.size(28.dp), strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (state.isPlaying) "Pause" else "Play",
                                Modifier.size(42.dp),
                            )
                        }
                    }
                    IconButton(onClick = connection::next, enabled = state.hasNext, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(40.dp))
                    }
                    IconButton(onClick = connection::cycleRepeat) {
                        val (icon, desc) = when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Icons.Rounded.RepeatOne to "Repeat one"
                            Player.REPEAT_MODE_ALL -> Icons.Rounded.Repeat to "Repeat all"
                            else -> Icons.Rounded.Repeat to "Repeat off"
                        }
                        Icon(
                            icon, desc,
                            tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) accent else onSurface.copy(alpha = 0.7f),
                        )
                    }
                }
            }

            UpNextPanel(
                state = state,
                connection = connection,
                expandedTopPx = statusTopPx + with(density) { 72.dp.toPx() },
                peekPx = with(density) { UpNextPeekHeight.toPx() } + navBottomPx,
                handle = upNext,
            )
        }
    }
}

private enum class DragTarget { NONE, PLAYER, UP_NEXT }
