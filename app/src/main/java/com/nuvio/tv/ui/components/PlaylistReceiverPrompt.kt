package com.nuvio.tv.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.playlist.PlaylistReceiver
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow

/** Asks whether a computer may send its playlists here, and says when they have arrived. */
@Composable
internal fun PlaylistReceiverPrompt(receiver: PlaylistReceiver) {
    val context = LocalContext.current
    LaunchedEffect(receiver) {
        receiver.received.collect { computer ->
            Toast.makeText(context, context.getString(R.string.playlist_received, computer), Toast.LENGTH_LONG).show()
        }
    }
    val request by receiver.request.collectAsStateWithLifecycle()
    val current = request ?: return
    // It can show up while the remote is being used, so a stray press must not accept.
    val refuse = remember { FocusRequester() }
    LaunchedEffect(current) { refuse.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = { current.answer(false) },
        title = stringResource(R.string.playlist_receive_title, current.computer),
        subtitle = stringResource(R.string.playlist_receive_message)
    ) {
        SettingsDialogActionRow {
            Box(Modifier.focusRequester(refuse)) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.playlist_receive_refuse),
                    onClick = { current.answer(false) }
                )
            }
            SettingsDialogActionButton(
                text = stringResource(R.string.playlist_receive_accept),
                onClick = { current.answer(true) },
                primary = true
            )
        }
    }
}
