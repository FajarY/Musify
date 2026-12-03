package com.cryothink.musify.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.cryothink.musify.sync.SyncState
import com.cryothink.musify.ui.theme.MusifyTheme

@Composable
fun SyncBanner(
    state: SyncState,
    wifiOnly: Boolean,
    playlistName: (String) -> String?,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = state.progress
    val title: String
    val detail: String?
    val fraction: Float?
    when {
        state.waitingForNetwork -> {
            title = if (wifiOnly) "Waiting for Wi-Fi" else "Waiting for a connection"
            detail = "Sync starts automatically once you're connected"
            fraction = null
        }
        p.checkingPlaylistId != null -> {
            title = "Checking for changes"
            detail = playlistName(p.checkingPlaylistId)
            fraction = null
        }
        p.totalVideos > 0 -> {
            title = "Downloading video ${minOf(p.finishedVideos + 1, p.totalVideos)} of ${p.totalVideos}"
            detail = "Keeps going if you leave the app"
            fraction = p.finishedVideos.toFloat() / p.totalVideos
        }
        p.totalDownloads > 0 -> {
            val done = p.finishedDownloads + p.failedDownloads
            title = "Downloading ${minOf(done + 1, p.totalDownloads)} of ${p.totalDownloads}"
            detail = if (p.failedDownloads > 0) "${p.failedDownloads} failed" else "Keeps going if you leave the app"
            fraction = p.overallFraction
        }
        else -> {
            title = "Syncing"
            detail = null
            fraction = null
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (detail != null) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
            Spacer(Modifier.height(10.dp))
            val barModifier = Modifier
                .padding(end = 8.dp)
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
            if (fraction != null) {
                val animated by animateFloatAsState(fraction, label = "sync")
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = barModifier,
                    color = MusifyTheme.colors.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            } else {
                LinearProgressIndicator(
                    modifier = barModifier,
                    color = MusifyTheme.colors.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                )
            }
        }
    }
}
