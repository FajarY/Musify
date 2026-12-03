package com.cryothink.musify.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.cryothink.musify.playback.PlayerConnection
import kotlinx.coroutines.delay

/** Current playback position, refreshed while playing. */
@Composable
fun rememberPosition(connection: PlayerConnection, key: Any?, playing: Boolean, eventPosition: Long = 0): State<Long> {
    val position = remember { mutableLongStateOf(connection.positionMs) }
    // Re-read on every reported position jump (seeks), not just while playing: otherwise a seek
    // while paused moves the video but leaves the seek bar and time where they were.
    LaunchedEffect(key, playing, eventPosition) {
        position.longValue = connection.positionMs
        while (playing) {
            delay(200)
            position.longValue = connection.positionMs
        }
    }
    return position
}

/**
 * Thin YouTube-style seek bar. Dragging only previews the new position; the seek happens on
 * release so the audio doesn't stutter.
 */
@Composable
fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    onScrub: (Long?) -> Unit = {},
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction
        ?: if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Canvas(
        modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0) onSeek((offset.x / size.width * durationMs).toLong().coerceIn(0, durationMs))
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { o ->
                        dragFraction = (o.x / size.width).coerceIn(0f, 1f)
                        onScrub((dragFraction!! * durationMs).toLong())
                    },
                    onDragEnd = {
                        dragFraction?.let { if (durationMs > 0) onSeek((it * durationMs).toLong()) }
                        dragFraction = null
                        onScrub(null)
                    },
                    onDragCancel = { dragFraction = null; onScrub(null) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                        onScrub((dragFraction!! * durationMs).toLong())
                    },
                )
            },
    ) {
        val y = size.height / 2
        val track = if (dragFraction != null) 6.dp.toPx() else 4.dp.toPx()
        drawLine(inactiveColor, Offset(0f, y), Offset(size.width, y), track, StrokeCap.Round)
        val x = size.width * fraction
        drawLine(activeColor, Offset(0f, y), Offset(x, y), track, StrokeCap.Round)
        val thumb = if (dragFraction != null) 9.dp.toPx() else 6.dp.toPx()
        drawCircle(activeColor, thumb, Offset(x, y))
    }
}
