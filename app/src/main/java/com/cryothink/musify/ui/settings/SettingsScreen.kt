package com.cryothink.musify.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cryothink.musify.BuildConfig
import com.cryothink.musify.data.AudioQuality
import com.cryothink.musify.data.ThemeMode
import com.cryothink.musify.data.VideoQuality
import com.cryothink.musify.ui.BackgroundPermissions
import com.cryothink.musify.ui.LibraryViewModel
import com.cryothink.musify.ui.LocalBottomInset
import com.cryothink.musify.ui.LocalContainer
import com.cryothink.musify.ui.LocalSnackbar
import com.cryothink.musify.ui.components.formatBytes
import com.cryothink.musify.ui.components.songCount
import com.cryothink.musify.ui.theme.MusifyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: LibraryViewModel, onBack: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    val bottomInset = LocalBottomInset.current

    var batteryOk by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        batteryOk = BackgroundPermissions.isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }
    var themeDialog by remember { mutableStateOf(false) }
    var qualityDialog by remember { mutableStateOf(false) }
    var videoQualityDialog by remember { mutableStateOf(false) }
    var confirmDeleteVideos by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.padding(bottom = bottomInset),
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 16.dp,
            ),
        ) {
            item { Section("Appearance") }
            item {
                SettingRow(
                    icon = Icons.Rounded.DarkMode,
                    title = "Theme",
                    subtitle = settings.themeMode.label,
                    onClick = { themeDialog = true },
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SettingRow(
                        icon = Icons.Rounded.Palette,
                        title = "Material You colors",
                        subtitle = "Match colors to your wallpaper",
                        onClick = { container.settings.update { it.copy(dynamicColor = !it.dynamicColor) } },
                        trailing = {
                            Switch(
                                checked = settings.dynamicColor,
                                onCheckedChange = { v -> container.settings.update { it.copy(dynamicColor = v) } },
                            )
                        },
                    )
                }
            }

            item { Section("Downloads") }
            item {
                SettingRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Audio quality",
                    subtitle = "${settings.audioQuality.label} · applies to new downloads",
                    onClick = { qualityDialog = true },
                )
            }
            item {
                SettingRow(
                    icon = Icons.Rounded.Wifi,
                    title = "Download on Wi-Fi only",
                    subtitle = "Syncs wait until you're on Wi-Fi",
                    onClick = { container.settings.update { it.copy(wifiOnly = !it.wifiOnly) } },
                    trailing = {
                        Switch(
                            checked = settings.wifiOnly,
                            onCheckedChange = { v -> container.settings.update { it.copy(wifiOnly = v) } },
                        )
                    },
                )
            }
            item {
                SettingRow(
                    icon = Icons.Rounded.Storage,
                    title = "Downloaded music",
                    subtitle = "${songCount(storage.count)} · ${formatBytes(storage.bytes)}",
                )
            }

            item { Section("Video") }
            item {
                SettingRow(
                    icon = Icons.Rounded.OndemandVideo,
                    title = "Download videos",
                    subtitle = "Also download each song's video when syncing. Uses much more space.",
                    onClick = { container.settings.update { it.copy(downloadVideos = !it.downloadVideos) } },
                    trailing = {
                        Switch(
                            checked = settings.downloadVideos,
                            onCheckedChange = { v -> container.settings.update { it.copy(downloadVideos = v) } },
                        )
                    },
                )
            }
            item {
                SettingRow(
                    icon = Icons.Rounded.HighQuality,
                    title = "Video quality",
                    subtitle = "${settings.videoQuality.label} · ${settings.videoQuality.perMinute}",
                    onClick = { videoQualityDialog = true },
                )
            }
            item {
                SettingRow(
                    icon = Icons.Rounded.VideoLibrary,
                    title = "Downloaded videos",
                    subtitle = if (storage.videoCount == 0) "No videos downloaded"
                    else "${storage.videoCount} ${if (storage.videoCount == 1) "video" else "videos"} · " +
                        "${formatBytes(storage.videoBytes)} · tap to delete all",
                    onClick = if (storage.videoCount > 0) ({ confirmDeleteVideos = true }) else null,
                )
            }

            item { Section("Background playback") }
            item {
                SettingRow(
                    icon = if (batteryOk) Icons.Rounded.CheckCircle else Icons.Rounded.BatteryChargingFull,
                    title = "Battery optimization",
                    subtitle = if (batteryOk) "Unrestricted, so playback won't be stopped"
                    else "Restricted. Tap to let Musify run in the background",
                    iconTint = if (batteryOk) null else MusifyTheme.colors.accent,
                    onClick = { BackgroundPermissions.requestIgnoreBatteryOptimizations(context) },
                )
            }
            // The phone brand's own background killer has a separate switch on many phones.
            BackgroundPermissions.oem?.let { oem ->
                item {
                    SettingRow(
                        icon = Icons.Rounded.RocketLaunch,
                        title = oem.title,
                        subtitle = oem.hint,
                        onClick = { BackgroundPermissions.openOemSettings(context) },
                    )
                }
            }
            item {
                SettingRow(
                    icon = Icons.AutoMirrored.Rounded.HelpOutline,
                    title = "Still stops in the background?",
                    subtitle = "Step-by-step help for ${BackgroundPermissions.brandName} phones on dontkillmyapp.com",
                    onClick = { BackgroundPermissions.openGuide(context) },
                )
            }
            item {
                SettingRow(
                    icon = Icons.Rounded.Info,
                    title = "App info",
                    subtitle = "Notifications, battery and other system settings",
                    onClick = { BackgroundPermissions.openAppDetails(context) },
                )
            }

            item { Section("About") }
            item {
                SettingRow(
                    icon = null,
                    title = "Musify ${BuildConfig.VERSION_NAME}",
                    subtitle = "Free software under the GNU GPL v3, with no warranty. Uses NewPipeExtractor. " +
                        "Not affiliated with YouTube or Google.",
                )
            }
        }
    }

    if (themeDialog) {
        ChoiceDialog(
            title = "Theme",
            options = ThemeMode.entries,
            selected = settings.themeMode,
            label = { it.label },
            description = { null },
            onSelect = { m -> container.settings.update { it.copy(themeMode = m) }; themeDialog = false },
            onDismiss = { themeDialog = false },
        )
    }
    if (videoQualityDialog) {
        ChoiceDialog(
            title = "Video quality",
            options = VideoQuality.entries,
            selected = settings.videoQuality,
            label = { it.label },
            description = { it.perMinute },
            onSelect = { q -> container.settings.update { it.copy(videoQuality = q) }; videoQualityDialog = false },
            onDismiss = { videoQualityDialog = false },
        )
    }
    if (confirmDeleteVideos) {
        AlertDialog(
            onDismissRequest = { confirmDeleteVideos = false },
            title = { Text("Delete all videos?") },
            text = {
                Text(
                    "Removes ${storage.videoCount} downloaded " +
                        "${if (storage.videoCount == 1) "video" else "videos"} (${formatBytes(storage.videoBytes)}). " +
                        "Songs stay downloaded.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmDeleteVideos = false; vm.deleteAllVideos() }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteVideos = false }) { Text("Cancel") } },
        )
    }
    if (qualityDialog) {
        ChoiceDialog(
            title = "Audio quality",
            options = AudioQuality.entries,
            selected = settings.audioQuality,
            label = { it.label },
            description = { it.description },
            onSelect = { q -> container.settings.update { it.copy(audioQuality = q) }; qualityDialog = false },
            onDismiss = { qualityDialog = false },
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 56.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    iconTint: androidx.compose.ui.graphics.Color? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = {
            if (icon != null) {
                Icon(icon, null, tint = iconTint ?: MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Spacer(Modifier.width(24.dp))
            }
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

/**
 * Single-choice dialog. Rows span the full dialog width (no inner content padding), so the
 * press highlight fills the row edge to edge and is clipped by the dialog's rounded shape,
 * instead of a small square inside a padded text area.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    description: (T) -> String?,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(Modifier.padding(top = 24.dp, bottom = 12.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
                )
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEach { option ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) }
                                .padding(horizontal = 24.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == selected, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(label(option), style = MaterialTheme.typography.bodyLarge)
                                description(option)?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 12.dp, top = 4.dp),
                ) { Text("Close") }
            }
        }
    }
}
