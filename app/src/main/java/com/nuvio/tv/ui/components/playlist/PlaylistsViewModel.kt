package com.nuvio.tv.ui.components.playlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.domain.model.Playlist
import com.nuvio.tv.domain.model.PlaylistItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val store: PlaylistStore
) : ViewModel() {
    /** Null until the first read from disk. */
    val playlists: StateFlow<List<Playlist>?> =
        store.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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

    fun toggle(id: String, item: PlaylistItem) {
        viewModelScope.launch { store.toggle(id, item) }
    }
}
