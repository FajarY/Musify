package com.cryothink.musify.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.media3.common.Player
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cryothink.musify.playback.PlayerConnection
import com.cryothink.musify.playback.PlayerUiState
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.marquee
import com.cryothink.musify.ui.theme.MusifyTheme

private val RowHeight = 60.dp
private val VerticalPadding = 8.dp

/** Height the mini player takes above the navigation bar: progress line + padded content row. */
val MiniPlayerHeight = 2.dp + VerticalPadding + RowHeight + VerticalPadding

/** Flat, full-width bar docked to the bottom, with the progress line along its top edge. */
@Composable
fun MiniPlayer(
    state: PlayerUiState,
    connection: PlayerConnection,
    onExpand: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    modifier: Modifier = Modifier,
    /** Set when the song's video should play in the thumbnail (full player closed). */
    videoPlayer: Player? = null,
) {
    val current = state.current ?: return
    val position by rememberPosition(connection, current.mediaId, state.isPlaying, state.eventPositionMs)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            // Swipe up: the full player follows the finger.
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { onDrag(it) },
                onDragStopped = { v -> onDragEnd(v) },
            )
            .clickable(onClick = onExpand),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.navigationBarsPadding()) {
            LinearProgressIndicator(
                // Read the position only when drawing, so the bar ticking doesn't recompose the rest
                // (which would keep restarting the title's marquee).
                progress = {
                    val d = state.durationMs
                    if (d > 0) (position.toFloat() / d).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MusifyTheme.colors.accent,
                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = VerticalPadding)
                    .height(RowHeight)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (videoPlayer != null) {
                    VideoFrame(
                        videoPlayer,
                        current.artworkUri,
                        ContentScale.Crop,
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(6.dp)),
                        iconSize = 20.dp,
                    )
                } else {
                    AnimatedContent(
                        targetState = current.artworkUri,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "miniArt",
                    ) { art ->
                        Artwork(art, Modifier.size(44.dp), corner = 6.dp, iconSize = 20.dp)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        current.title,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        modifier = Modifier.marquee(),
                    )
                    Text(
                        current.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.marquee(),
                    )
                }
                IconButton(onClick = connection::togglePlay) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(30.dp),
                    )
                }
                IconButton(onClick = connection::next, enabled = state.hasNext) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}
