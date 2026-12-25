package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.theme.NuvioTheme
import coil3.compose.AsyncImage
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.focusable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.core.playlist.Saga
import com.nuvio.tv.core.playlist.SagaOrder
import com.nuvio.tv.core.playlist.Sagas
import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.Glass
import com.nuvio.tv.ui.components.NuvioDialog
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.Flow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SagaViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val playlists: PlaylistStore,
    progress: WatchProgressRepository
) : ViewModel() {
    /** The films already seen. */
    val seen: Flow<Set<String>> = progress.observeWatchedMovieIds()

    /** Saves the films of a saga, and makes the playlist that plays them one after the other. */
    fun add(saga: Saga, order: SagaOrder, done: () -> Unit) {
        viewModelScope.launch {
            // The library shows the last added first: added backwards, the first film leads.
            for (film in order.films.asReversed()) {
                if (!library.isInLibrary(film.id, "movie").first()) {
                    library.toggleDefault(
                        LibraryEntryInput(
                            itemId = film.id,
                            itemType = "movie",
                            title = film.name,
                            year = film.year.toIntOrNull(),
                            imdbId = film.id,
                            poster = film.poster,
                            releaseInfo = film.year
                        )
                    )
                    delay(3)
                }
            }
            val name = if (saga.orders.size > 1) "${saga.name} : ${order.label}" else saga.name
            if (playlists.playlists.first().none { it.name == name }) {
                val id = playlists.create(name)
                order.films.forEach { playlists.toggle(id, PlaylistItem(it.id, "movie", it.name, poster = it.poster)) }
            }
            done()
        }
    }
}

/** On the page of a film that belongs to a saga. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SagaButton(metaId: String, imdbId: String?, onFocused: () -> Unit) {
    // Some catalogues name films their own way: the IMDb number is then given apart.
    val here = remember(metaId, imdbId) { listOfNotNull(metaId, imdbId).firstOrNull { Sagas.of(it) != null } }
    val saga = Sagas.of(here) ?: return
    val viewModel: SagaViewModel = hiltViewModel()
    val context = LocalContext.current
    var open by remember(metaId) { mutableStateOf(false) }
    var chosen by remember(metaId) { mutableIntStateOf(0) }
    LabelledActionButton(
        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
        text = "Regarder la saga",
        checked = false,
        onClick = { open = true },
        onFocused = onFocused
    )
    if (!open) return
    val add = { order: SagaOrder ->
        open = false
        viewModel.add(saga, order) {
            Toast.makeText(context, "Saga ajoutée à ta bibliothèque et en playlist.", Toast.LENGTH_LONG).show()
        }
    }
    if (!Glass.old) {
        val openFilm = LocalOpenFilm.current
        val seen by viewModel.seen.collectAsState(emptySet())
        SagaWindow(saga, here, seen, chosen, { chosen = it }, add, { open = false }) { film ->
            if (film.id != here) {
                open = false
                openFilm(film.id)
            }
        }
        return
    }
    val order = saga.orders[chosen.coerceIn(0, saga.orders.lastIndex)]
    NuvioDialog(
        onDismiss = { open = false },
        title = saga.name,
        subtitle = "${order.films.size} films, dans l'ordre",
        width = 820.dp,
        usePlatformDefaultWidth = false
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (saga.orders.size > 1) {
                saga.orders.forEachIndexed { index, each ->
                    Button(onClick = { chosen = index }) {
                        Text((if (index == chosen) "● " else "○ ") + each.label, maxLines = 1)
                    }
                }
            }
        }
        SagaPosters(order, here)
        Button(
            onClick = { add(order) }
        ) { Text("Ajouter la saga à ma bibliothèque") }
    }
}

/** The films in order, numbered; it opens on the film whose page is behind. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SagaPosters(order: SagaOrder, here: String?) {
    val row = rememberLazyListState()
    LaunchedEffect(order) { row.scrollToItem((order.films.indexOfFirst { it.id == here } - 1).coerceAtLeast(0)) }
    val shape = RoundedCornerShape(10.dp)
    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
        itemsIndexed(order.films, key = { _, film -> film.id }) { index, film ->
            var focused by remember { mutableStateOf(false) }
            Column(Modifier.width(104.dp).onFocusChanged { focused = it.isFocused }.focusable()) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(shape)
                        .background(NuvioTheme.colors.BackgroundCard)
                        .then(
                            if (focused) Modifier.border(3.dp, Color.White, shape)
                            else if (film.id == here) Modifier.border(2.dp, NuvioTheme.colors.Secondary, shape)
                            else Modifier
                        )
                ) {
                    AsyncImage(film.poster, film.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Text(
                        "${index + 1}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(6.dp)
                            .background(Color.Black.copy(alpha = .62f), RoundedCornerShape(50))
                            .padding(horizontal = 9.dp, vertical = 2.dp)
                    )
                }
                Text(film.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(film.year, fontSize = 11.sp, color = NuvioTheme.colors.TextTertiary)
            }
        }
    }
}
