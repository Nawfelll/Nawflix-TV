package com.nuvio.tv.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.playlist.toExtraItem
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.Playlist
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.titlesOf
import com.nuvio.tv.domain.model.wouldLoop
import com.nuvio.tv.ui.components.GridContentCard
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.components.playlist.PlaylistDialogButton
import com.nuvio.tv.ui.components.playlist.PlaylistNameDialog
import com.nuvio.tv.ui.components.playlist.PlaylistsViewModel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

internal sealed interface PlaylistDialog {
    data object Create : PlaylistDialog
    data class Rename(val playlist: Playlist) : PlaylistDialog
    data class Delete(val playlist: Playlist) : PlaylistDialog
    data class AddPlaylist(val playlistId: String) : PlaylistDialog
    data class Item(val playlistId: String, val item: PlaylistItem) : PlaylistDialog
    data class Seasons(val playlistId: String, val itemKey: String? = null) : PlaylistDialog
    data class Extra(val playlistId: String, val preview: MetaPreview) : PlaylistDialog
}

/** The list of playlists, or the inside of [open]. */
internal fun LazyGridScope.libraryPlaylistContent(
    playlists: List<Playlist>,
    open: Playlist?,
    starting: Boolean,
    posterCardStyle: PosterCardStyle,
    /** Goes to "Launch" inside a playlist, and in the list to the last one opened, or to "New" when it is empty. */
    focusRequester: FocusRequester,
    lastOpenId: String?,
    onOpen: (String) -> Unit,
    onStart: (id: String, inOrder: Boolean) -> Unit,
    onDialog: (PlaylistDialog) -> Unit,
    extras: List<MetaPreview>,
    onDiscovery: (id: String, on: Boolean) -> Unit
) {
    if (open == null) {
        if (playlists.isEmpty()) {
            item(key = "playlist_hint", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.playlist_empty_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
        }
        val focusId = lastOpenId?.takeIf { id -> playlists.any { it.id == id } } ?: playlists.firstOrNull()?.id
        items(playlists, key = { "playlist_${it.id}" }) { playlist ->
            PlaylistCard(
                name = playlist.name,
                titles = remember(playlists, playlist.id) { playlists.titlesOf(playlist.id) },
                style = posterCardStyle,
                modifier = if (playlist.id == focusId) Modifier.focusRequester(focusRequester) else Modifier,
                onClick = { onOpen(playlist.id) }
            )
        }
        item(key = "playlist_new") {
            PlaylistTile(
                label = stringResource(R.string.playlist_new),
                detail = "",
                style = posterCardStyle,
                onClick = { onDialog(PlaylistDialog.Create) },
                modifier = if (playlists.isEmpty()) Modifier.focusRequester(focusRequester) else Modifier
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.size(40.dp).align(Alignment.Center)
                )
            }
        }
        return
    }

    item(key = "playlist_header", span = { GridItemSpan(maxLineSpan) }) {
        PlaylistHeader(
            playlist = open,
            count = remember(playlists, open.id) { playlists.titlesOf(open.id).size },
            starting = starting,
            canAddPlaylist = playlists.any { !playlists.wouldLoop(open.id, it.id) },
            focusRequester = focusRequester,
            onStart = { inOrder -> onStart(open.id, inOrder) },
            onDialog = onDialog,
            onDiscovery = { onDiscovery(open.id, !open.discovery) }
        )
    }
    items(open.items, key = { "playlist_item_${it.key}" }) { item ->
        if (item.isPlaylist) {
            PlaylistCard(
                name = playlists.firstOrNull { it.id == item.id }?.name ?: item.name,
                titles = remember(playlists, item.id) { playlists.titlesOf(item.id) },
                style = posterCardStyle,
                onClick = { onDialog(PlaylistDialog.Item(open.id, item)) }
            )
        } else {
            GridContentCard(
                item = remember(item) { item.toMetaPreview() },
                posterCardStyle = posterCardStyle,
                onClick = { onDialog(PlaylistDialog.Item(open.id, item)) }
            )
        }
    }
    if (extras.isNotEmpty()) {
        item(key = "playlist_extras_title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                text = stringResource(R.string.playlist_extras),
                style = MaterialTheme.typography.titleLarge,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.padding(top = NuvioTheme.spacing.lg)
            )
        }
        items(extras, key = { "playlist_extra_${it.apiType}:${it.id}" }) { preview ->
            GridContentCard(
                item = preview,
                posterCardStyle = posterCardStyle,
                onClick = { onDialog(PlaylistDialog.Extra(open.id, preview)) }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlaylistHeader(
    playlist: Playlist,
    count: Int,
    starting: Boolean,
    canAddPlaylist: Boolean,
    focusRequester: FocusRequester,
    onStart: (inOrder: Boolean) -> Unit,
    onDialog: (PlaylistDialog) -> Unit,
    onDiscovery: () -> Unit
) {
    val colors = ButtonDefaults.colors(
        containerColor = NuvioTheme.colors.BackgroundCard,
        contentColor = NuvioTheme.colors.TextPrimary
    )
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (count == 0) stringResource(R.string.playlist_no_title)
            else stringResource(R.string.playlist_channel_hint, titleCount(count)),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            Button(
                onClick = { if (!starting && count > 0) onStart(false) },
                modifier = Modifier.focusRequester(focusRequester),
                colors = colors
            ) {
                Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    text = stringResource(if (starting) R.string.playlist_starting else R.string.playlist_start),
                    modifier = Modifier.padding(start = NuvioTheme.spacing.sm)
                )
            }
            Button(onClick = { if (!starting && count > 0) onStart(true) }, colors = colors) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.playlist_start_in_order), modifier = Modifier.padding(start = NuvioTheme.spacing.sm))
            }
            if (playlist.items.any { it.isSeries }) {
                Button(onClick = { onDialog(PlaylistDialog.Seasons(playlist.id)) }, colors = colors) {
                    Text(stringResource(R.string.playlist_seasons))
                }
            }
            Button(onClick = onDiscovery, colors = colors) {
                Text(stringResource(if (playlist.discovery) R.string.playlist_discovery_on else R.string.playlist_discovery_off))
            }
            if (canAddPlaylist) {
                Button(onClick = { onDialog(PlaylistDialog.AddPlaylist(playlist.id)) }, colors = colors) {
                    Text(stringResource(R.string.playlist_add_playlist))
                }
            }
            Button(onClick = { onDialog(PlaylistDialog.Rename(playlist)) }, colors = colors) {
                Text(stringResource(R.string.playlist_rename))
            }
            Button(onClick = { onDialog(PlaylistDialog.Delete(playlist)) }, colors = colors) {
                Text(stringResource(R.string.library_list_delete))
            }
        }
    }
}

@Composable
private fun titleCount(count: Int): String = pluralStringResource(R.plurals.playlist_title_count, count, count)

/** Up to four posters in a square block, like a folder. */
@Composable
private fun PlaylistCard(
    name: String,
    titles: List<PlaylistItem>,
    style: PosterCardStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posters = remember(titles) { titles.mapNotNull { it.poster?.takeIf(String::isNotBlank) }.take(4) }
    PlaylistTile(name, titleCount(titles.size), style, onClick, modifier) {
        when {
            posters.size >= 4 -> Column(Modifier.fillMaxSize()) {
                posters.chunked(2).forEach { pair ->
                    Row(Modifier.weight(1f)) {
                        pair.forEach { Poster(it, Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
            }
            posters.isNotEmpty() -> Row(Modifier.fillMaxSize()) {
                posters.forEach { Poster(it, Modifier.weight(1f).fillMaxHeight()) }
            }
            else -> Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = NuvioTheme.colors.TextTertiary,
                modifier = Modifier.size(40.dp).align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun Poster(url: String, modifier: Modifier) {
    AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlaylistTile(
    label: String,
    detail: String,
    style: PosterCardStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val shape = remember(style.cornerRadius) { RoundedCornerShape(style.cornerRadius) }
    Column(Modifier.width(style.width)) {
        Card(
            onClick = onClick,
            modifier = modifier.width(style.width).height(style.height),
            shape = CardDefaults.shape(shape = shape),
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundCard,
                focusedContainerColor = NuvioTheme.colors.BackgroundCard
            ),
            border = CardDefaults.border(
                focusedBorder = Border(NuvioTheme.focusRing.border(style.focusedBorderWidth), shape = shape)
            ),
            scale = CardDefaults.scale(focusedScale = style.focusedScale)
        ) {
            Box(Modifier.fillMaxSize().background(Color.Transparent), content = content)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = NuvioTheme.spacing.sm)
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.labelMedium,
            color = NuvioTheme.colors.TextTertiary,
            maxLines = 1
        )
    }
}

@Composable
internal fun LibraryPlaylistDialogs(
    dialog: PlaylistDialog?,
    playlists: List<Playlist>,
    viewModel: PlaylistsViewModel,
    onOpenPlaylist: (String) -> Unit,
    onOpenTitle: (PlaylistItem) -> Unit,
    onDeleted: () -> Unit,
    onDialog: (PlaylistDialog) -> Unit,
    onDismiss: () -> Unit
) {
    when (dialog) {
        null -> Unit
        PlaylistDialog.Create -> PlaylistNameDialog(
            title = stringResource(R.string.playlist_new),
            initialName = "",
            onSave = { viewModel.create(it); onDismiss() },
            onDismiss = onDismiss
        )
        is PlaylistDialog.Rename -> PlaylistNameDialog(
            title = stringResource(R.string.playlist_rename),
            initialName = dialog.playlist.name,
            onSave = { viewModel.rename(dialog.playlist.id, it); onDismiss() },
            onDismiss = onDismiss
        )
        is PlaylistDialog.Delete -> ChoiceDialog(
            title = stringResource(R.string.playlist_delete_title, dialog.playlist.name),
            subtitle = stringResource(R.string.playlist_delete_message),
            onDismiss = onDismiss
        ) { firstFocus ->
            PlaylistDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.focusRequester(firstFocus)
            )
            PlaylistDialogButton(
                text = stringResource(R.string.library_list_delete),
                danger = true,
                onClick = {
                    viewModel.delete(dialog.playlist.id)
                    onDismiss()
                    onDeleted()
                }
            )
        }
        is PlaylistDialog.Item -> ChoiceDialog(title = dialog.item.name, onDismiss = onDismiss) { firstFocus ->
            PlaylistDialogButton(
                text = stringResource(
                    if (dialog.item.isPlaylist) R.string.playlist_open else R.string.cw_action_go_to_details
                ),
                onClick = {
                    onDismiss()
                    if (dialog.item.isPlaylist) onOpenPlaylist(dialog.item.id) else onOpenTitle(dialog.item)
                },
                modifier = Modifier.focusRequester(firstFocus)
            )
            if (dialog.item.isSeries) {
                PlaylistDialogButton(
                    text = stringResource(R.string.playlist_seasons),
                    onClick = { onDialog(PlaylistDialog.Seasons(dialog.playlistId, dialog.item.key)) }
                )
            }
            PlaylistDialogButton(
                text = stringResource(R.string.playlist_remove_item),
                onClick = {
                    viewModel.toggle(dialog.playlistId, dialog.item)
                    onDismiss()
                }
            )
        }
        is PlaylistDialog.Extra -> ChoiceDialog(title = dialog.preview.name, onDismiss = onDismiss) { firstFocus ->
            PlaylistDialogButton(
                text = stringResource(R.string.playlist_extra_add),
                onClick = {
                    viewModel.addExtra(dialog.playlistId, dialog.preview)
                    onDismiss()
                },
                modifier = Modifier.focusRequester(firstFocus)
            )
            PlaylistDialogButton(
                text = stringResource(R.string.cw_action_go_to_details),
                onClick = {
                    onDismiss()
                    onOpenTitle(dialog.preview.toExtraItem())
                }
            )
            PlaylistDialogButton(
                text = stringResource(R.string.playlist_extra_refuse),
                onClick = {
                    viewModel.refuseExtra(dialog.preview)
                    onDismiss()
                }
            )
        }
        is PlaylistDialog.Seasons -> {
            val series = playlists.firstOrNull { it.id == dialog.playlistId }?.items.orEmpty().filter { it.isSeries }
            val item = series.firstOrNull { it.key == dialog.itemKey } ?: series.singleOrNull()
            if (item != null) {
                SeasonsDialog(item, viewModel, onDismiss) { hidden ->
                    viewModel.setHiddenSeasons(dialog.playlistId, item.key, hidden)
                }
            } else {
                ChoiceDialog(title = stringResource(R.string.playlist_seasons_which), onDismiss = onDismiss) { firstFocus ->
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(series, key = { it.key }) { other ->
                            PlaylistDialogButton(
                                text = other.name,
                                onClick = { onDialog(PlaylistDialog.Seasons(dialog.playlistId, other.key)) },
                                modifier = if (other.key == series.first().key) Modifier.focusRequester(firstFocus) else Modifier
                            )
                        }
                    }
                }
            }
        }
        is PlaylistDialog.AddPlaylist -> {
            val parent = playlists.firstOrNull { it.id == dialog.playlistId } ?: return
            val choices = playlists.filter { !playlists.wouldLoop(parent.id, it.id) }
            ChoiceDialog(
                title = stringResource(R.string.playlist_add_playlist),
                subtitle = parent.name,
                onDismiss = onDismiss
            ) { firstFocus ->
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(choices, key = { it.id }) { choice ->
                        val link = PlaylistItem.of(choice)
                        PlaylistDialogButton(
                            text = choice.name,
                            icon = Icons.Default.Check.takeIf { _ -> parent.items.any { it.key == link.key } },
                            checkable = true,
                            onClick = { viewModel.toggle(parent.id, link) },
                            modifier = if (choice.id == choices.first().id) {
                                Modifier.focusRequester(firstFocus)
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }
    }
}

/** Untick the seasons of [item] that should not play from this playlist. */
@Composable
private fun SeasonsDialog(
    item: PlaylistItem,
    viewModel: PlaylistsViewModel,
    onDismiss: () -> Unit,
    onChange: (List<Int>) -> Unit
) {
    var loading by remember(item.key) { mutableStateOf(true) }
    var seasons by remember(item.key) { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    val firstFocus = remember(item.key) { FocusRequester() }
    LaunchedEffect(item.key) {
        seasons = viewModel.seasons(item).orEmpty()
        loading = false
        firstFocus.requestFocusAfterFrames()
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = item.name,
        subtitle = stringResource(
            when {
                loading -> R.string.playlist_seasons_loading
                seasons.isEmpty() -> R.string.playlist_seasons_error
                seasons.keys.all { it in item.hiddenSeasons } -> R.string.playlist_seasons_empty
                else -> R.string.playlist_seasons_hint
            }
        ),
        width = 460.dp
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (seasons.size > 1) {
                item(key = "all") {
                    val allShown = seasons.keys.none { it in item.hiddenSeasons }
                    PlaylistDialogButton(
                        text = stringResource(if (allShown) R.string.playlist_seasons_none else R.string.playlist_seasons_all),
                        onClick = { onChange(if (allShown) seasons.keys.sorted() else emptyList()) },
                        modifier = Modifier.focusRequester(firstFocus)
                    )
                }
            }
            items(seasons.toList(), key = { it.first }) { (season, episodes) ->
                val shown = season !in item.hiddenSeasons
                PlaylistDialogButton(
                    text = pluralStringResource(R.plurals.playlist_season_episodes, episodes, season, episodes),
                    icon = Icons.Default.Check.takeIf { shown },
                    checkable = true,
                    onClick = {
                        onChange((if (shown) item.hiddenSeasons + season else item.hiddenSeasons - season).sorted())
                    },
                    modifier = if (seasons.size == 1) Modifier.focusRequester(firstFocus) else Modifier
                )
            }
        }
        if (seasons.isEmpty()) {
            PlaylistDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                modifier = Modifier.focusRequester(firstFocus)
            )
        }
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    content: @Composable (FocusRequester) -> Unit
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = subtitle, width = 460.dp) {
        content(firstFocus)
    }
}

private fun PlaylistItem.toMetaPreview() = MetaPreview(
    id = id,
    type = ContentType.fromString(type),
    rawType = type,
    name = name,
    poster = poster,
    posterShape = PosterShape.POSTER,
    background = background,
    logo = logo,
    description = null,
    releaseInfo = null,
    imdbRating = null,
    genres = emptyList()
)
