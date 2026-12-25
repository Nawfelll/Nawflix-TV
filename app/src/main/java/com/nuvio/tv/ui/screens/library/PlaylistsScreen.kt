package com.nuvio.tv.ui.screens.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.playlist.PlaylistsViewModel
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/** The Playlists tab: home-made TV channels, then the inside of the one that is open. */
@Composable
fun PlaylistsScreen(
    onNavigateToDetail: (String, String, String?) -> Unit,
    /** Starts a playlist as a channel; false when nothing in it can be played. */
    onPlay: suspend (id: String, inOrder: Boolean) -> Boolean,
    viewModel: PlaylistsViewModel = hiltViewModel()
) {
    // Nothing to draw until the first read from disk, which takes a few milliseconds.
    val playlists = viewModel.playlists.collectAsState().value ?: return
    val cardSize by viewModel.cardSize.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val focusRequester = remember { FocusRequester() }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastOpenId by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<PlaylistDialog?>(null) }
    var starting by remember { mutableStateOf(false) }
    val open = playlists.firstOrNull { it.id == openId }
    val cardStyle = remember(cardSize) {
        PosterCardDefaults.Style.copy(
            width = cardSize.widthDp.dp,
            height = (cardSize.widthDp * 3 / 2).dp,
            cornerRadius = cardSize.cornerRadiusDp.dp
        )
    }

    val extras by viewModel.extras.collectAsState()
    // Loaded when the playlist opens: adding or refusing a title only removes its card.
    LaunchedEffect(open?.id) { viewModel.loadExtras(open?.id) }

    BackHandler(enabled = open != null) { openId = null }
    LaunchedEffect(open?.id) {
        if (open != null) lastOpenId = open.id
        runCatching { gridState.scrollToItem(0) }
        focusRequester.requestFocusAfterFrames()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(cardStyle.width),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .background(NuvioTheme.colors.Background)
            .focusRestorer(focusRequester),
        contentPadding = PaddingValues(
            start = NuvioTheme.spacing.xxxl,
            end = NuvioTheme.spacing.xxxl,
            top = NuvioTheme.spacing.xl,
            bottom = NuvioTheme.spacing.xxl
        ),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
    ) {
        libraryPlaylistContent(
            playlists = playlists,
            open = open,
            starting = starting,
            posterCardStyle = cardStyle,
            focusRequester = focusRequester,
            lastOpenId = lastOpenId,
            onOpen = { openId = it },
            onStart = { id, inOrder ->
                starting = true
                scope.launch {
                    val started = onPlay(id, inOrder)
                    starting = false
                    if (!started) Toast.makeText(context, R.string.playlist_nothing_to_play, Toast.LENGTH_LONG).show()
                }
            },
            onDialog = { dialog = it },
            extras = extras,
            onDiscovery = viewModel::setDiscovery
        )
    }

    LibraryPlaylistDialogs(
        dialog = dialog,
        playlists = playlists,
        viewModel = viewModel,
        onOpenPlaylist = { openId = it },
        onOpenTitle = { onNavigateToDetail(it.id, it.type, it.addonBaseUrl) },
        onDeleted = {
            openId = null
            lastOpenId = null
        },
        onDialog = { dialog = it },
        onDismiss = { dialog = null }
    )
}