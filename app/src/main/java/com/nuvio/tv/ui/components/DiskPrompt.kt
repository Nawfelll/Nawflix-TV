package com.nuvio.tv.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.nuvio.tv.data.mediaserver.disk.Disks
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow

/** Offers to add a disk the first time it is plugged, and says what was found on it. */
@Composable
internal fun DiskPrompt(disks: Disks, enabled: Boolean) {
    val context = LocalContext.current
    LaunchedEffect(disks) {
        disks.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }
    val offer by disks.offer.collectAsStateWithLifecycle()
    val askForAccess = rememberDiskAccessRequest(disks)
    val volume = offer.takeIf { enabled } ?: return
    // It can show up while the remote is being used, so a stray press must not answer yes.
    val refuse = remember { FocusRequester() }
    LaunchedEffect(volume.id) { refuse.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = { disks.postpone(volume) },
        title = stringResource(R.string.disk_offer_title),
        subtitle = stringResource(R.string.disk_offer_message, volume.name) +
            if (disks.allowed) "" else "\n\n" + stringResource(R.string.disk_offer_access)
    ) {
        SettingsDialogActionRow {
            Box(Modifier.focusRequester(refuse)) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.disk_offer_refuse),
                    onClick = { disks.refuse(volume) }
                )
            }
            SettingsDialogActionButton(
                text = stringResource(R.string.disk_offer_accept),
                onClick = { if (!disks.accept(volume)) askForAccess() },
                primary = true
            )
        }
    }
}

/** Opens what Android shows to let the app read the files of a disk. */
@Composable
internal fun rememberDiskAccessRequest(disks: Disks): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { disks.onResume() }
    return {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            launcher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else if (!context.openFileAccessSettings()) {
            Toast.makeText(context, context.getString(R.string.disk_access_page_missing), Toast.LENGTH_LONG).show()
        }
    }
}

private fun Context.openFileAccessSettings(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
    val pages = listOf(
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)),
        // Some televisions only have the list of every app.
        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    )
    return pages.any { page -> runCatching { startActivity(page) }.isSuccess }
}
