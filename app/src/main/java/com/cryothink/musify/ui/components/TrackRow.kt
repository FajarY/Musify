package com.cryothink.musify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cryothink.musify.data.db.TrackEntity
import com.cryothink.musify.data.db.TrackStatus
import com.cryothink.musify.data.youtube.PlaylistLink
import com.cryothink.musify.ui.theme.MusifyTheme

data class TrackActions(
    val onPlay: (TrackEntity) -> Unit,
    val onPlayNext: (TrackEntity) -> Unit,
    val onAddToQueue: (TrackEntity) -> Unit,
    val onRetry: (TrackEntity) -> Unit,
    val onDownloadVideo: (TrackEntity) -> Unit = {},
    val onDeleteVideo: (TrackEntity) -> Unit = {},
)

@Composable
fun TrackRow(
    track: TrackEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    downloadProgress: Float?,
    actions: TrackActions,
    modifier: Modifier = Modifier,
) {
    val playable = track.isPlayable
    val accent = MusifyTheme.colors.accent
    val clickable = playable || track.status == TrackStatus.FAILED || track.status == TrackStatus.UNAVAILABLE
    Row(
        modifier
            .fillMaxWidth()
            .clickable(enabled = clickable) {
                if (playable) actions.onPlay(track) else actions.onRetry(track)
            }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp)) {
            Artwork(
                artModel(track.artworkPath, track.thumbnailUrl),
                Modifier
                    .fillMaxSize()
                    .alpha(if (playable) 1f else 0.45f),
                corner = 6.dp,
                iconSize = 20.dp,
            )
            if (isCurrent) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    NowPlayingBars(isPlaying, Color.White)
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = when {
                    isCurrent -> accent
                    playable -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                },
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
            Text(
                subtitle(track, downloadProgress),
                style = MaterialTheme.typography.bodyMedium,
                color = if (track.status == TrackStatus.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.marquee(),
            )
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            when (track.status) {
                TrackStatus.DOWNLOADING -> {
                    val p = downloadProgress
                    if (p != null && p >= 0f) {
                        CircularProgressIndicator(
                            progress = { p }, modifier = Modifier.size(20.dp), strokeWidth = 2.dp,
                            color = accent, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    } else {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
                    }
                }
                TrackStatus.PENDING -> Icon(
                    Icons.Rounded.Download, contentDescription = "Waiting to download",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
                TrackStatus.FAILED -> IconButton(onClick = { actions.onRetry(track) }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Retry download")
                }
                TrackStatus.UNAVAILABLE -> Icon(
                    Icons.Rounded.Block, contentDescription = "Unavailable",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp),
                )
                TrackStatus.DOWNLOADED -> TrackMenu(track, actions)
            }
        }
    }
}

@Composable
private fun TrackMenu(track: TrackEntity, actions: TrackActions) {
    var open by remember { mutableStateOf(false) }
    val uri = LocalUriHandler.current
    IconButton(onClick = { open = true }) {
        Icon(Icons.Rounded.MoreVert, contentDescription = "More options",
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DropdownMenu(
        expanded = open,
        onDismissRequest = { open = false },
        shadowElevation = 0.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        DropdownMenuItem(
            text = { Text("Play next") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null) },
            onClick = { open = false; actions.onPlayNext(track) },
        )
        DropdownMenuItem(
            text = { Text("Add to queue") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
            onClick = { open = false; actions.onAddToQueue(track) },
        )
        if (track.hasVideo) {
            DropdownMenuItem(
                text = {
                    Text(
                        buildString {
                            append("Delete video")
                            if (track.videoSize > 0) append(" · ${formatBytes(track.videoSize)}")
                        },
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null) },
                onClick = { open = false; actions.onDeleteVideo(track) },
            )
        } else {
            DropdownMenuItem(
                text = { Text("Download video") },
                leadingIcon = { Icon(Icons.Rounded.OndemandVideo, null) },
                onClick = { open = false; actions.onDownloadVideo(track) },
            )
        }
        DropdownMenuItem(
            text = { Text("Open in YouTube Music") },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
            onClick = { open = false; runCatching { uri.openUri(PlaylistLink.musicWatchUrl(track.videoId)) } },
        )
    }
}

private fun subtitle(track: TrackEntity, progress: Float?): String {
    val duration = if (track.durationSec > 0) " · ${formatDuration(track.durationSec)}" else ""
    return when (track.status) {
        TrackStatus.DOWNLOADED -> track.artist + duration + if (track.hasVideo) " · Video" else ""
        TrackStatus.PENDING -> "${track.artist} · Waiting to download"
        TrackStatus.DOWNLOADING ->
            if (progress != null && progress >= 0f) "Downloading ${(progress * 100).toInt()}%"
            else "Preparing download…"
        TrackStatus.FAILED -> "Download failed · tap to retry"
        TrackStatus.UNAVAILABLE -> "Unavailable on YouTube and YouTube Music · tap to retry"
    }
}

