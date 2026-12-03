package com.cryothink.musify.ui.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Scrolls single-line text that doesn't fit, looping with a pause; static when it fits. */
fun Modifier.marquee(): Modifier = basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 1500,
    repeatDelayMillis = 2000,
    velocity = 32.dp,
)
