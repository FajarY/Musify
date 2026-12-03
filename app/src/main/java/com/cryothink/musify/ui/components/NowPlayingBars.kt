package com.cryothink.musify.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Three bouncing bars that mark the song that's playing. They rest when paused. */
@Composable
fun NowPlayingBars(playing: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 18.dp) {
    val transition = rememberInfiniteTransition(label = "bars")
    val durations = intArrayOf(520, 380, 610)
    val heights = durations.map { d ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(d), RepeatMode.Reverse),
            label = "bar$d",
        )
    }
    val resting = floatArrayOf(0.45f, 0.8f, 0.6f)
    val h0 by heights[0]
    val h1 by heights[1]
    val h2 by heights[2]
    val values = if (playing) floatArrayOf(h0, h1, h2) else resting

    Canvas(modifier.size(size)) {
        val gap = this.size.width * 0.14f
        val barW = (this.size.width - gap * 2) / 3
        values.forEachIndexed { i, v ->
            val h = this.size.height * v
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), this.size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2, barW / 2),
            )
        }
    }
}
