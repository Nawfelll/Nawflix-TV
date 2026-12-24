package com.nuvio.tv.ui.components.playlist

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.holding
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

/** "In Comedies", "In Evening and Comedies", "In 3 playlists". Null when no playlist holds the title. */
@Composable
fun heldInPlaylistsLabel(item: PlaylistItem, viewModel: PlaylistsViewModel = hiltViewModel()): String? {
    val playlists by viewModel.playlists.collectAsState()
    val holders = remember(playlists, item.key) { playlists.orEmpty().holding(item.key) }
    return when (holders.size) {
        0 -> null
        1 -> stringResource(R.string.playlist_held_one, holders[0].name)
        2 -> stringResource(R.string.playlist_held_two, holders[0].name, holders[1].name)
        else -> stringResource(R.string.playlist_held_many, holders.size)
    }
}

/** The menu entry of a title. It keeps its check as long as one playlist holds the title. */
@Composable
fun AddToPlaylistButton(item: PlaylistItem, onClick: () -> Unit) {
    val held = heldInPlaylistsLabel(item)
    PlaylistDialogButton(
        text = held ?: stringResource(R.string.playlist_add_to),
        icon = Icons.Default.Check.takeIf { held != null },
        onClick = onClick
    )
}

/** Tick the playlists a film or series belongs to, or start a new one with it. */
@Composable
fun AddToPlaylistDialog(
    item: PlaylistItem,
    onDismiss: () -> Unit,
    viewModel: PlaylistsViewModel = hiltViewModel()
) {
    val playlists = viewModel.playlists.collectAsState().value ?: return
    var naming by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }

    if (naming) {
        PlaylistNameDialog(
            title = stringResource(R.string.playlist_new),
            initialName = "",
            onSave = { name ->
                viewModel.create(name, item)
                naming = false
            },
            onDismiss = { naming = false }
        )
        return
    }

    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.playlist_add_to),
        subtitle = item.name,
        width = 460.dp
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
            // Room for the focused button, which grows a little.
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(playlists, key = { it.id }) { playlist ->
                PlaylistDialogButton(
                    text = playlist.name,
                    icon = Icons.Default.Check.takeIf { _ -> playlist.items.any { it.key == item.key } },
                    checkable = true,
                    onClick = { viewModel.toggle(playlist.id, item) },
                    modifier = if (playlist.id == playlists.first().id) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
            item(key = "new") {
                PlaylistDialogButton(
                    text = stringResource(R.string.playlist_new),
                    icon = Icons.Default.Add,
                    onClick = { naming = true },
                    modifier = if (playlists.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaylistDialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    checkable: Boolean = false,
    danger: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                if (checkable) {
                    role = Role.Checkbox
                    toggleableState = if (icon != null) ToggleableState.On else ToggleableState.Off
                }
            },
        colors = ButtonDefaults.colors(
            containerColor = if (danger) Color(0xFF4A2323) else NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var editing by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) { fieldFocus.requestFocusAfterFrames() }
    NuvioDialog(onDismiss = onDismiss, title = title, width = 460.dp) {
        androidx.compose.material3.OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus)
                .onFocusChanged { if (!it.isFocused) editing = false }
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val select = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                        native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                        native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                    if (select && !editing && native.action == AndroidKeyEvent.ACTION_DOWN) {
                        editing = true
                        keyboard?.show()
                    }
                    false
                },
            readOnly = !editing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                editing = false
                keyboard?.hide()
                saveFocus.requestFocus()
            }),
            label = { androidx.compose.material3.Text(stringResource(R.string.library_list_name_label)) },
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedTextColor = NuvioTheme.colors.TextPrimary,
                unfocusedTextColor = NuvioTheme.colors.TextPrimary,
                focusedContainerColor = NuvioTheme.colors.BackgroundCard,
                unfocusedContainerColor = NuvioTheme.colors.BackgroundCard,
                focusedBorderColor = NuvioTheme.colors.FocusRing,
                unfocusedBorderColor = NuvioTheme.colors.Border,
                focusedLabelColor = NuvioTheme.colors.TextSecondary,
                unfocusedLabelColor = NuvioTheme.colors.TextTertiary,
                cursorColor = NuvioTheme.colors.FocusRing
            )
        )
        PlaylistDialogButton(
            text = stringResource(R.string.action_save),
            onClick = { if (name.isNotBlank()) onSave(name) else fieldFocus.requestFocus() },
            modifier = Modifier.focusRequester(saveFocus)
        )
    }
}
