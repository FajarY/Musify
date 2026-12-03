package com.cryothink.musify.ui.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.cryothink.musify.data.VideoView
import com.cryothink.musify.ui.components.Artwork
import com.cryothink.musify.ui.components.formatBytes
import com.cryothink.musify.ui.theme.MusifyTheme

/**
 * The player's video. A TextureView surface so it can be clipped, faded and moved with the
 * player sheet; the artwork shows until the first frame arrives, so there's no black flash.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoFrame(
    player: Player,
    artworkUri: Uri?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    iconSize: Dp = 64.dp,
    /** Covers the surface until the first frame; the artwork by default. */
    shutter: (@Composable () -> Unit)? = null,
) {
    // ContentFrame emits the surface and the shutter as siblings (no container of its own), so
    // without this Box the shutter becomes a separate item of whatever Row/Column holds the
    // frame: in the mini player it took the whole bar until the first video frame arrived.
    Box(modifier.clipToBounds()) {
        ContentFrame(
            player = player,
            modifier = Modifier.fillMaxSize(),
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            contentScale = contentScale,
            keepContentOnReset = false,
            shutter = shutter ?: { Artwork(artworkUri, Modifier.fillMaxSize(), corner = 0.dp, iconSize = iconSize) },
        )
    }
}

/** "Song | Video" switch shown when the playing song has a downloaded video. */
@Composable
fun SongVideoToggle(showVideo: Boolean, onChange: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
    ) {
        Row(Modifier.padding(3.dp)) {
            Segment("Song", selected = !showVideo) { onChange(false) }
            Segment("Video", selected = showVideo) { onChange(true) }
        }
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "segment",
    )
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "segmentText",
    )
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .clickable(onClick = onClick)
            .height(30.dp)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/**
 * Top-right of the full player: download the video (no video yet), progress + cancel (while
 * downloading), or a menu with the view switch and "Delete video" (has a video).
 */
@Composable
fun VideoAction(
    hasVideo: Boolean,
    downloadProgress: Float?,
    showingVideo: Boolean,
    videoView: VideoView,
    videoSize: Long,
    videoHeight: Int,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onToggleView: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = MusifyTheme.colors.accent
    when {
        downloadProgress != null -> IconButton(onClick = onCancel) {
            Box(contentAlignment = Alignment.Center) {
                if (downloadProgress >= 0f) {
                    CircularProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    )
                } else {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = accent)
                }
                Icon(Icons.Rounded.Close, contentDescription = "Cancel video download", modifier = Modifier.size(14.dp))
            }
        }
        !hasVideo -> IconButton(onClick = onDownload) {
            Icon(Icons.Rounded.OndemandVideo, contentDescription = "Download video")
        }
        else -> {
            var open by remember { mutableStateOf(false) }
            IconButton(onClick = { open = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Video options")
            }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                shadowElevation = 0.dp,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                if (showingVideo) {
                    val full = videoView == VideoView.FULL
                    DropdownMenuItem(
                        text = { Text(if (full) "Show big video" else "Show full video") },
                        leadingIcon = { Icon(if (full) Icons.Rounded.Fullscreen else Icons.Rounded.FitScreen, null) },
                        onClick = { open = false; onToggleView() },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            buildString {
                                append("Delete video")
                                if (videoHeight > 0) append(" · ${videoHeight}p")
                                if (videoSize > 0) append(" · ${formatBytes(videoSize)}")
                            },
                        )
                    },
                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                    onClick = { open = false; onDelete() },
                )
            }
        }
    }
}
