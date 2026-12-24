@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.mediaserver.ServerConnection
import com.nuvio.tv.data.mediaserver.ServerMediaKind
import com.nuvio.tv.data.mediaserver.disk.DiskCandidate
import com.nuvio.tv.data.mediaserver.disk.DiskFile
import com.nuvio.tv.data.mediaserver.disk.DiskGroup
import com.nuvio.tv.data.mediaserver.disk.DiskMatch
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.rememberDiskAccessRequest
import com.nuvio.tv.ui.screens.account.InputField
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
internal fun DisksSettingsContent(
    initialFocusRequester: FocusRequester,
    viewModel: DisksViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var titlesOf by rememberSaveable { mutableStateOf<String?>(null) }
    var returning by remember { mutableStateOf(false) }
    val titles = uiState.disks.firstOrNull { it.connection.id == titlesOf }

    BackHandler(enabled = titles != null) {
        titlesOf = null
        returning = true
    }
    if (titles != null) {
        DiskTitlesContent(titles, viewModel)
        return
    }
    LaunchedEffect(Unit) {
        if (returning) initialFocusRequester.requestFocusAfterFrames()
        returning = false
    }
    DiskList(uiState, viewModel, initialFocusRequester, onOpenTitles = { titlesOf = it })
}

@Composable
private fun DiskList(
    uiState: DisksUiState,
    viewModel: DisksViewModel,
    initialFocusRequester: FocusRequester,
    onOpenTitles: (String) -> Unit
) {
    val disks = viewModel.disks
    val askForAccess = rememberDiskAccessRequest(disks)
    var allowed by remember { mutableStateOf(disks.allowed) }
    LifecycleResumeEffect(Unit) {
        allowed = disks.allowed
        onPauseOrDispose { }
    }
    var removing by remember { mutableStateOf<ServerConnection?>(null) }

    DiskPage(stringResource(R.string.disk_title), stringResource(R.string.disk_settings_subtitle)) {
        item(key = "disk_refresh") {
            SettingsActionRow(
                title = stringResource(R.string.disk_look_for),
                subtitle = stringResource(
                    if (uiState.disks.isEmpty() && uiState.others.isEmpty()) R.string.disk_none else R.string.disk_look_for_description
                ),
                leadingIcon = Icons.Default.Sync,
                onClick = disks::refresh,
                modifier = Modifier.focusRequester(initialFocusRequester)
            )
        }
        if (!allowed && uiState.disks.isNotEmpty()) {
            item(key = "disk_access") {
                SettingsActionRow(
                    title = stringResource(R.string.disk_allow),
                    subtitle = stringResource(R.string.disk_access_missing),
                    leadingIcon = Icons.Default.Lock,
                    onClick = askForAccess
                )
            }
        }
        items(uiState.others, key = { "add_${it.id}" }) { volume ->
            SettingsActionRow(
                title = stringResource(R.string.disk_add, volume.name),
                subtitle = stringResource(R.string.disk_add_description),
                leadingIcon = Icons.Default.Add,
                onClick = { if (!disks.accept(volume)) askForAccess() }
            )
        }
        uiState.disks.forEach { disk ->
            val connection = disk.connection
            item(key = "label_${connection.id}") { ServerSectionLabel("${connection.name} · ${disk.status()}") }
            item(key = "titles_${connection.id}") {
                SettingsActionRow(
                    title = stringResource(R.string.disk_titles),
                    subtitle = if (disk.unknown.isEmpty()) {
                        stringResource(R.string.disk_titles_description)
                    } else {
                        pluralStringResource(R.plurals.disk_unknown_count, disk.unknown.size, disk.unknown.size)
                    },
                    leadingIcon = Icons.Default.Movie,
                    onClick = { onOpenTitles(connection.id) }
                )
            }
            item(key = "read_${connection.id}") {
                SettingsActionRow(
                    title = stringResource(R.string.disk_read_again),
                    subtitle = stringResource(R.string.disk_read_again_description),
                    leadingIcon = Icons.Default.Storage,
                    enabled = disk.plugged && disk.reading == null,
                    onClick = { disks.readAgain(connection.remoteServerId) }
                )
            }
            item(key = "remove_${connection.id}") {
                SettingsActionRow(
                    title = stringResource(R.string.disk_remove),
                    subtitle = stringResource(R.string.disk_remove_description),
                    leadingIcon = Icons.Default.Delete,
                    onClick = { removing = connection }
                )
            }
        }
    }

    removing?.let { connection ->
        NuvioDialog(
            onDismiss = { removing = null },
            title = stringResource(R.string.disk_remove_title, connection.name),
            subtitle = stringResource(R.string.disk_remove_description)
        ) {
            SettingsDialogActionRow {
                SettingsDialogActionButton(text = stringResource(R.string.action_cancel), onClick = { removing = null })
                SettingsDialogActionButton(
                    text = stringResource(R.string.disk_remove),
                    onClick = {
                        removing = null
                        disks.remove(connection)
                    },
                    primary = true
                )
            }
        }
    }
}

/** Every title of the disk, the ones to identify first. Choosing one lets the user say what it is. */
@Composable
private fun DiskTitlesContent(disk: DiskState, viewModel: DisksViewModel) {
    var correcting by remember { mutableStateOf<DiskGroup?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    val first = (disk.unknown + disk.known).firstOrNull()?.key

    DiskPage(disk.connection.name, stringResource(R.string.disk_titles_help)) {
        fun section(name: String, title: @Composable () -> String, groups: List<DiskGroup>) {
            if (groups.isEmpty()) return
            item(key = name) { ServerSectionLabel(title()) }
            items(groups, key = { "$name|${it.key}" }) { group ->
                SettingsActionRow(
                    title = group.title?.let { title -> listOfNotNull(title.name, title.year?.let { "($it)" }).joinToString(" ") } ?: group.name,
                    subtitle = group.files.first().name,
                    value = group.files.size.takeIf { it > 1 }?.let { pluralStringResource(R.plurals.disk_file_count, it, it) },
                    leadingIcon = Icons.Default.Movie,
                    onClick = { correcting = group },
                    modifier = if (group.key == first) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
        }
        section("unknown", { stringResource(R.string.disk_unknown) }, disk.unknown)
        section("known", { stringResource(R.string.disk_known) }, disk.known)
    }

    correcting?.let { group ->
        DiskCorrectionDialog(
            matches = listOf(DiskMatch(disk.connection.remoteServerId, group)),
            onDismiss = { correcting = null },
            viewModel = viewModel
        )
    }
}

/** Asks which file is wrong when there are several, then what it really is. */
@Composable
internal fun DiskCorrectionDialog(
    matches: List<DiskMatch>,
    onDismiss: () -> Unit,
    viewModel: DisksViewModel = hiltViewModel()
) {
    var chosen by remember { mutableStateOf(matches.singleOrNull { it.files.size == 1 }?.let { it to null as DiskFile? }) }
    chosen?.let { (match, file) ->
        IdentifyDialog(match.group, file, viewModel, onDismiss) { choice ->
            if (choice.imdb != match.group.title?.imdb) viewModel.identify(match, choice, file)
            onDismiss()
        }
        return
    }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.disk_which_file), width = 640.dp) {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            matches.forEachIndexed { index, match ->
                val all = match.group.files
                val whole = match.files.size == 1
                val first = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier
                item {
                    SettingsActionRow(
                        title = if (all.size > 1) pluralStringResource(R.plurals.disk_file_count, all.size, all.size) else all.first().name,
                        subtitle = if (all.size > 1) all.joinToString(", ") { it.name } else all.first().path.substringBeforeLast('/', ""),
                        onClick = { chosen = match to null },
                        modifier = first
                    )
                }
                if (!whole) {
                    items(match.files) { file ->
                        SettingsActionRow(
                            title = file.name,
                            subtitle = file.path.substringBeforeLast('/', ""),
                            onClick = { chosen = match to file }
                        )
                    }
                }
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
        }
    }
}

/** What can be corrected apart: each film, but a series only as a whole. */
private val DiskMatch.files: List<DiskFile>
    get() = if (group.kind == ServerMediaKind.MOVIE) group.files else group.files.take(1)

/** What the button that corrects [group] says. */
@Composable
internal fun correctionLabel(group: DiskGroup): String = stringResource(
    when {
        group.title == null -> R.string.disk_identify_title
        group.kind == ServerMediaKind.SERIES -> R.string.disk_wrong_series
        else -> R.string.disk_wrong_film
    }
)

/** Every film or series with that name: the year tells them apart. */
@Composable
private fun IdentifyDialog(
    group: DiskGroup,
    file: DiskFile?,
    viewModel: DisksViewModel,
    onDismiss: () -> Unit,
    onChosen: (DiskCandidate) -> Unit
) {
    val search by viewModel.search.collectAsStateWithLifecycle()
    var text by remember(group.key) { mutableStateOf(group.files.first().title) }
    LaunchedEffect(group.key) {
        viewModel.clearSearch()
        viewModel.search(group.kind, text)
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(if (group.title == null) R.string.disk_identify_title else R.string.disk_choose_title),
        subtitle = (file ?: group.files.first()).name,
        width = 640.dp
    ) {
        InputField(
            value = text,
            onValueChange = { text = it },
            placeholder = stringResource(R.string.disk_identify_hint),
            imeAction = ImeAction.Search,
            onImeAction = { viewModel.search(group.kind, text) },
            modifier = Modifier.fillMaxWidth()
        )
        val results = search.results
        val message = when {
            search.searching -> R.string.disk_identify_searching
            search.failed -> R.string.disk_identify_failed
            results?.isEmpty() == true -> R.string.disk_identify_nothing
            else -> null
        }
        if (message != null) {
            Text(
                text = stringResource(message),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
        }
        if (!results.isNullOrEmpty()) {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(results, key = { it.imdb }) { choice ->
                    SettingsActionRow(
                        title = choice.name,
                        subtitle = stringResource(R.string.disk_current).takeIf { choice.imdb == group.title?.imdb },
                        value = choice.year?.toString(),
                        onClick = { onChosen(choice) }
                    )
                }
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
            SettingsDialogActionButton(
                text = stringResource(R.string.disk_identify_search),
                onClick = { viewModel.search(group.kind, text) },
                primary = true
            )
        }
    }
}

@Composable
private fun DiskPage(title: String, subtitle: String, content: LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsDetailHeader(title = title, subtitle = subtitle)
        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val listState = rememberLazyListState()
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content
                )
                SettingsVerticalScrollIndicators(state = listState)
            }
        }
    }
}

@Composable
private fun DiskState.status(): String = when {
    reading != null && reading.total > 0 -> stringResource(R.string.disk_status_reading_count, reading.done, reading.total)
    reading != null -> stringResource(R.string.disk_status_reading)
    !plugged -> stringResource(R.string.disk_status_unplugged)
    else -> pluralStringResource(R.plurals.disk_film_count, films, films) + ", " +
        pluralStringResource(R.plurals.disk_series_count, series, series)
}
