package com.cryothink.musify.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.cryothink.musify.playback.PlayerConnection
import com.cryothink.musify.playback.PlayerUiState
import com.cryothink.musify.playback.QueueEntry
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.marquee
import com.cryothink.musify.ui.components.NowPlayingBars
import com.cryothink.musify.ui.components.songCount
import com.cryothink.musify.ui.theme.MusifyTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lets the full player drive the panel: a swipe up on the player opens Up next. */
class UpNextHandle {
    internal var dragBy: (Float) -> Unit = {}
    internal var settle: (Float) -> Unit = {}
    internal var isClosed: () -> Boolean = { true }

    fun drag(dy: Float) = dragBy(dy)
    fun release(velocity: Float) = settle(velocity)
    val closed: Boolean get() = isClosed()
}

/** Height of the "Up next" bar when the panel is closed (above the navigation bar). */
val UpNextPeekHeight = 64.dp

/**
 * The queue as a panel inside the full player. Drag its header (or tap it) to move it between
 * closed, half and full height. The list scrolls at any height; pulling the list down from its
 * top moves the panel down.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxWithConstraintsScope.UpNextPanel(
    state: PlayerUiState,
    connection: PlayerConnection,
    expandedTopPx: Float,
    peekPx: Float,
    handle: UpNextHandle? = null,
) {
    val scope = rememberCoroutineScope()
    val totalHeight = constraints.maxHeight.toFloat()
    val rowWidthPx = constraints.maxWidth.toFloat()
    val collapsedY = totalHeight - peekPx
    val halfY = maxOf(expandedTopPx, totalHeight * 0.45f)
    val anchors = remember(collapsedY, halfY, expandedTopPx) { listOf(expandedTopPx, halfY, collapsedY) }

    var panelY by remember { mutableFloatStateOf(collapsedY) }
    var anchor by remember { mutableStateOf(2) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // Keep the resting position right if the available height changes.
    LaunchedEffect(anchors) { if (settleJob?.isActive != true) panelY = anchors[anchor] }

    val currentAnchors by rememberUpdatedState(anchors)

    fun dragBy(dy: Float) {
        settleJob?.cancel()
        val a = currentAnchors
        panelY = (panelY + dy).coerceIn(a.first(), a.last())
    }

    fun settleTo(index: Int, velocity: Float = 0f) {
        settleJob?.cancel()
        anchor = index
        val target = currentAnchors[index]
        settleJob = scope.launch {
            animate(
                initialValue = panelY,
                targetValue = target,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
            ) { value, _ -> panelY = value }
        }
    }

    fun settle(velocity: Float) {
        val a = currentAnchors
        val index = when {
            velocity < -1000f -> a.indices.lastOrNull { a[it] < panelY - 1f } ?: 0
            velocity > 1000f -> a.indices.firstOrNull { a[it] > panelY + 1f } ?: a.lastIndex
            else -> a.indices.minBy { abs(a[it] - panelY) }
        }
        settleTo(index, velocity)
    }

    val isClosed = abs(panelY - collapsedY) < 1f
    handle?.let { h ->
        h.dragBy = ::dragBy
        h.settle = ::settle
        h.isClosed = { abs(panelY - currentAnchors.last()) < 1f }
    }
    BackHandler(enabled = !isClosed) { settleTo(2) }

    val nestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // List is at its top and the finger keeps pulling down: move the panel instead.
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    dragBy(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val resting = currentAnchors.any { abs(it - panelY) < 1f }
                if (!resting) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    val listState = rememberLazyListState()

    val next = state.queue.getOrNull(state.queuePosition + 1)

    // ---- Reordering & removal ----------------------------------------------------------------
    // A local copy of the queue: a drag reorders it immediately, then the player is told once on
    // drop. It's refreshed from the player whenever no drag is in progress.
    val queueItems = remember { mutableStateListOf<KeyedEntry>() }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragStartPos by remember { mutableIntStateOf(-1) }
    val removing = remember { mutableStateMapOf<String, Boolean>() }
    val latestQueue by rememberUpdatedState(state.queue)
    val density = LocalDensity.current
    val edgePx = with(density) { 72.dp.toPx() }
    // Auto-scroll speed at the very edge; slower the further from it.
    val maxScrollPerSecond = with(density) { 320.dp.toPx() }

    LaunchedEffect(state.queue) {
        if (draggingKey == null) {
            val fresh = keyed(state.queue)
            queueItems.clear()
            queueItems.addAll(fresh)
            // The player has applied any pending removal; keys may now point at other entries.
            removing.clear()
        }
    }
    val currentKey = remember(state.queue, state.queuePosition) {
        keyed(state.queue).getOrNull(state.queuePosition)?.key
    }
    val currentPos = queueItems.indexOfFirst { it.key == currentKey }

    // While the panel is closed, keep the list on the playing song so it always opens there.
    // (Right after starting playback the queue briefly arrives in a provisional order; keying on
    // the song rather than a position means the final order wins.)
    LaunchedEffect(isClosed, currentKey, queueItems.size) {
        if (isClosed && currentPos >= 0) listState.scrollToItem(currentPos)
    }

    fun indexOfKey(key: String): Int? = keyed(latestQueue).firstOrNull { it.key == key }?.entry?.index

    fun startQueueDrag(key: String) {
        draggingKey = key
        dragOffset = 0f
        dragStartPos = queueItems.indexOfFirst { it.key == key }
    }

    fun queueDragBy(dy: Float) {
        val key = draggingKey ?: return
        dragOffset += dy
        val info = listState.layoutInfo
        val cur = info.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val from = queueItems.indexOfFirst { it.key == key }
        // Wait until the last swap has been laid out before swapping again.
        if (cur.index != from) return
        val top = cur.offset + dragOffset
        val center = top + cur.size / 2f
        val target = info.visibleItemsInfo.firstOrNull {
            it.key != key && it.key is String && center >= it.offset && center < it.offset + it.size
        }
        if (target != null) {
            val to = queueItems.indexOfFirst { it.key == target.key }
            if (from >= 0 && to >= 0) {
                // LazyColumn keeps its scroll anchored to the first visible item's key. When that
                // item is part of the swap the whole list would jump, so pin the position instead.
                val firstIndex = listState.firstVisibleItemIndex
                val firstOffset = listState.firstVisibleItemScrollOffset
                queueItems.add(to, queueItems.removeAt(from))
                dragOffset += (cur.offset - target.offset).toFloat()
                if (from == firstIndex || to == firstIndex) {
                    listState.requestScrollToItem(firstIndex, firstOffset)
                }
            }
        }
    }

    // While a song is held near the top or bottom edge, scroll steadily (even if the finger is
    // still), faster the closer it is to the edge.
    LaunchedEffect(draggingKey) {
        if (draggingKey == null) return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (draggingKey != null) {
            val now = withFrameNanos { it }
            val seconds = (now - lastFrame) / 1_000_000_000f
            lastFrame = now
            val key = draggingKey ?: break
            val info = listState.layoutInfo
            val cur = info.visibleItemsInfo.firstOrNull { it.key == key } ?: continue
            val top = cur.offset + dragOffset
            val bottom = top + cur.size
            val depth = when {
                bottom > info.viewportEndOffset - edgePx ->
                    ((bottom - (info.viewportEndOffset - edgePx)) / edgePx).coerceIn(0f, 1f)
                top < info.viewportStartOffset + edgePx ->
                    -(((info.viewportStartOffset + edgePx) - top) / edgePx).coerceIn(0f, 1f)
                else -> 0f
            }
            if (depth != 0f) {
                val consumed = listState.dispatchRawDelta(depth * maxScrollPerSecond * seconds)
                dragOffset += consumed
                if (consumed != 0f) queueDragBy(0f) // re-check which slot the song is over
            }
        }
    }

    fun endQueueDrag() {
        val key = draggingKey ?: return
        val newPos = queueItems.indexOfFirst { it.key == key }
        draggingKey = null
        dragOffset = 0f
        if (newPos >= 0 && newPos != dragStartPos) {
            connection.reorder(
                playOrder = queueItems.map { it.entry.index },
                movedIndex = queueItems[newPos].entry.index,
                newPosition = newPos,
            )
        }
    }

    Surface(
        modifier = Modifier
            .offset { IntOffset(0, panelY.roundToInt()) }
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val h = (totalHeight - panelY).roundToInt().coerceAtLeast(0)
                val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            // Header: drag handle + title. Dragging anywhere here moves the panel.
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(UpNextPeekHeight)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { dragBy(it) },
                        onDragStopped = { v -> settle(v) },
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { settleTo(if (anchor == 2) 1 else 2) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .size(width = 32.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Up next", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (anchor == 2 && next != null) "${next.title} · ${next.artist}"
                            else listOfNotNull(state.sourceName, songCount(state.queue.size)).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.marquee(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    // Hidden while closed (it would peek through the navigation bar), fades in as it opens.
                    .graphicsLayer {
                        alpha = ((collapsedY - panelY) / (collapsedY - halfY).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    }
                    .nestedScroll(nestedScroll),
                contentPadding = PaddingValues(
                    bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            ) {
                itemsIndexed(queueItems, key = { _, it -> it.key }) { pos, item ->
                    val isCurrent = item.key == currentKey
                    val isDragging = item.key == draggingKey
                    val rowModifier = if (isDragging) {
                        Modifier
                            .zIndex(1f)
                            .graphicsLayer { translationY = dragOffset }
                    } else {
                        Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        )
                    }
                    if (isCurrent) {
                        QueueRow(item.entry, isCurrent = true, playing = state.isPlaying, played = false, modifier = rowModifier) {}
                    } else {
                        // Removal needs a deliberate swipe of 40% of the row. By default a quick
                        // sideways flick (~125dp/s, easy to do while scrolling) would also remove it.
                        val dismissRef = remember { arrayOfNulls<SwipeToDismissBoxState>(1) }
                        @Suppress("DEPRECATION")
                        val dismiss = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                value == SwipeToDismissBoxValue.Settled ||
                                    abs(dismissRef[0]?.let { runCatching { it.requireOffset() }.getOrNull() } ?: 0f) >=
                                    rowWidthPx * 0.4f
                            },
                            positionalThreshold = { total -> total * 0.4f },
                        ).also { dismissRef[0] = it }
                        val isRemoving = removing[item.key] == true
                        AnimatedVisibility(
                            visible = !isRemoving,
                            enter = EnterTransition.None,
                            exit = shrinkVertically(tween(240)) + fadeOut(tween(200)),
                            modifier = rowModifier,
                        ) {
                            SwipeToDismissBox(
                                state = dismiss,
                                gesturesEnabled = !isDragging,
                                // Only fires for a real swipe by the user (watching the state's value
                                // also caught layout passes and removed songs nobody swiped).
                                onDismiss = {
                                    if (removing[item.key] != true) {
                                        removing[item.key] = true
                                        scope.launch {
                                            // Let the row slide out and collapse, then drop it from the
                                            // list right away, so the player's update changes nothing visible.
                                            delay(260)
                                            val index = indexOfKey(item.key)
                                            queueItems.removeAll { it.key == item.key }
                                            index?.let(connection::removeAt)
                                        }
                                    }
                                },
                                backgroundContent = {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .background(MaterialTheme.colorScheme.errorContainer)
                                            .padding(horizontal = 24.dp),
                                        contentAlignment = if (dismiss.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                                            Alignment.CenterStart
                                        } else {
                                            Alignment.CenterEnd
                                        },
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline, "Remove",
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                },
                            ) {
                                QueueRow(
                                    item.entry,
                                    isCurrent = false,
                                    playing = false,
                                    played = currentPos >= 0 && pos < currentPos,
                                    lifted = isDragging,
                                    dragHandle = Modifier.pointerInput(item.key) {
                                        detectDragGestures(
                                            onDragStart = { startQueueDrag(item.key) },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                queueDragBy(amount.y)
                                            },
                                            onDragEnd = { endQueueDrag() },
                                            onDragCancel = { endQueueDrag() },
                                        )
                                    },
                                ) {
                                    indexOfKey(item.key)?.let(connection::skipTo)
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
private fun QueueRow(
    entry: QueueEntry,
    isCurrent: Boolean,
    playing: Boolean,
    played: Boolean,
    modifier: Modifier = Modifier,
    lifted: Boolean = false,
    dragHandle: Modifier? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(
                if (isCurrent || lifted) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainer,
            )
            .clickable(enabled = !isCurrent, onClick = onClick)
            .padding(start = 20.dp, end = if (dragHandle != null) 4.dp else 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp)) {
            Artwork(entry.artworkUri, Modifier.fillMaxSize(), corner = 6.dp, iconSize = 18.dp)
            if (isCurrent) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { NowPlayingBars(playing, Color.White, size = 16.dp) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    isCurrent -> MusifyTheme.colors.accent
                    played -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
            Text(
                entry.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (played) 0.6f else 1f),
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
        }
        if (dragHandle != null) {
            Box(dragHandle.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "Drag to reorder",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * A queue entry keyed by its own id. Keys must never move between entries: list rows keep saved
 * state per key (including "swiped away"), so a key handed to another copy of the same song
 * would make that copy get removed too.
 */
private data class KeyedEntry(val key: String, val entry: QueueEntry)

private fun keyed(queue: List<QueueEntry>): List<KeyedEntry> = queue.map { KeyedEntry(it.uid, it) }
