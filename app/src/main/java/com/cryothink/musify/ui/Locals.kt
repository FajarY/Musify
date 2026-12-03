package com.cryothink.musify.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cryothink.musify.AppContainer

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/** Extra bottom padding screens need so content can scroll above the mini player. */
val LocalBottomInset = staticCompositionLocalOf<Dp> { 0.dp }

/** App-wide snackbar; each screen's Scaffold hosts it so it sits above the FAB and mini player. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }
