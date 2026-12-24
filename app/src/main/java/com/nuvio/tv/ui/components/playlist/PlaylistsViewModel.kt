package com.nuvio.tv.ui.components.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.playlist.PlaylistChannel
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.domain.model.Playlist
import com.nuvio.tv.domain.model.PlaylistItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PlaylistCardSize(val widthDp: Int = 126, val cornerRadiusDp: Int = 12)

@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val store: PlaylistStore,
    private val channel: PlaylistChannel,
    layoutPreferences: LayoutPreferenceDataStore
) : ViewModel() {
    /** Null until the first read from disk. */
    val playlists: StateFlow<List<Playlist>?> =
        store.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Poster size picked in the settings, the same as in the library. */
    val cardSize: StateFlow<PlaylistCardSize> =
        combine(
            layoutPreferences.posterCardWidthDp,
            layoutPreferences.posterCardCornerRadiusDp,
            ::PlaylistCardSize
        ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaylistCardSize())

    fun create(name: String, firstItem: PlaylistItem? = null) {
        if (name.isBlank()) return
        viewModelScope.launch { store.create(name, firstItem) }
    }

    fun rename(id: String, name: String) {
        if (name.isBlank()) return
        viewModelScope.launch { store.rename(id, name) }
    }

    fun delete(id: String) {
        viewModelScope.launch { store.delete(id) }
    }

    /** Seasons of a series with their number of episodes, or null when the series cannot be read. */
    suspend fun seasons(item: PlaylistItem): Map<Int, Int>? = channel.seasons(item)

    fun setHiddenSeasons(id: String, itemKey: String, seasons: List<Int>) {
        viewModelScope.launch { store.setHiddenSeasons(id, itemKey, seasons) }
    }

    fun toggle(id: String, item: PlaylistItem) {
        viewModelScope.launch { store.toggle(id, item) }
    }
}
