package com.cryothink.musify.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cryothink.musify.ui.AddResult
import com.cryothink.musify.ui.LocalBottomInset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A plain page rather than a bottom sheet: the field sits at the top, so the keyboard opening
 * doesn't push or re-lay out anything (a sheet resizes with the keyboard on every frame, which
 * stuttered).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddPlaylistScreen(
    initialText: String,
    onAdd: suspend (String) -> AddResult,
    onAdded: (AddResult) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable { mutableStateOf(initialText) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    fun submit() {
        if (busy || text.isBlank()) return
        busy = true
        scope.launch {
            when (val result = onAdd(text)) {
                is AddResult.Invalid -> {
                    error = result.reason
                    busy = false
                }
                else -> {
                    keyboard?.hide()
                    onAdded(result)
                }
            }
        }
    }

    // Open the keyboard once the page has finished sliding in, not during the transition.
    LaunchedEffect(Unit) {
        if (initialText.isNotBlank()) return@LaunchedEffect
        delay(350)
        runCatching { focus.requestFocus() }
    }

    Scaffold(
        modifier = Modifier.padding(bottom = LocalBottomInset.current),
        topBar = {
            TopAppBar(
                title = { Text("Add playlist") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Text(
                "Paste a link to a public YouTube or YouTube Music playlist. Musify downloads every song for offline listening.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                label = { Text("Playlist link") },
                placeholder = { Text("youtube.com/playlist?list=…") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                trailingIcon = {
                    if (text.isEmpty()) {
                        IconButton(onClick = {
                            clipboard.getText()?.text?.let { text = it.trim(); error = null }
                        }) { Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste") }
                    } else {
                        IconButton(onClick = { text = ""; error = null }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = ::submit,
                enabled = text.isNotBlank() && !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text("Add and sync")
                }
            }
        }
    }
}
