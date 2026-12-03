package com.cryothink.musify.ui.components

import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Local artwork file when we have one, otherwise the remote thumbnail. */
fun artModel(path: String?, url: String?): Any? = path?.let(::File) ?: url

@Composable
fun Artwork(
    model: Any?,
    modifier: Modifier = Modifier,
    corner: Dp = 8.dp,
    iconSize: Dp = 24.dp,
) {
    val context = LocalContext.current
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(iconSize),
        )
        if (model != null) {
            AsyncImage(
                model = remember(model) {
                    ImageRequest.Builder(context).data(model).crossfade(true).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Picks a tint from the artwork for backgrounds (full player, playlist header) and animates
 * between songs.
 */
@Composable
fun rememberArtworkColor(model: Any?, fallback: Color, dark: Boolean): State<Color> {
    val context = LocalContext.current
    val color = remember { Animatable(fallback) }
    LaunchedEffect(model, dark) {
        val target = withContext(Dispatchers.IO) {
            if (model == null) return@withContext null
            val request = ImageRequest.Builder(context)
                .data(model)
                .allowHardware(false)
                .size(128)
                .build()
            val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
                ?: return@withContext null
            val palette = Palette.from(result.image.toBitmap()).generate()
            val swatch = if (dark) {
                palette.darkVibrantSwatch ?: palette.darkMutedSwatch ?: palette.dominantSwatch
            } else {
                palette.lightVibrantSwatch ?: palette.lightMutedSwatch ?: palette.dominantSwatch
            }
            swatch?.rgb?.let { Color(it) }
        }
        color.animateTo(target ?: fallback, tween(600))
    }
    return color.asState()
}
