package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.Playlist
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.PlaylistPlay
import com.nuvio.tv.domain.model.wouldLoop
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Playlists of the active profile, kept on this device only. */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val moshi = Moshi.Builder().build()
    private val playlistsAdapter by lazy {
        moshi.adapter<List<Playlist>>(Types.newParameterizedType(List::class.java, Playlist::class.java))
    }
    private val historyAdapter by lazy {
        moshi.adapter<Map<String, List<PlaylistPlay>>>(
            Types.newParameterizedType(
                Map::class.java,
                String::class.java,
                Types.newParameterizedType(List::class.java, PlaylistPlay::class.java)
            )
        )
    }

    private fun store() = factory.get(profileManager.activeProfileId.value, FEATURE)

    val playlists: Flow<List<Playlist>> = profileManager.activeProfileId
        .flatMapLatest { profileId -> factory.get(profileId, FEATURE).data }
        .map { it[PLAYLISTS] }
        .distinctUntilChanged()
        .map(::readPlaylists)

    /** What was watched to the end from a playlist, by title, oldest first. */
    suspend fun history(): Map<String, List<PlaylistPlay>> = readHistory(store().data.first()[HISTORY])

    suspend fun create(name: String, firstItem: PlaylistItem? = null): String {
        val id = UUID.randomUUID().toString()
        edit { it + Playlist(id, name.trim(), listOfNotNull(firstItem)) }
        return id
    }

    suspend fun rename(id: String, name: String) = edit { all ->
        all.map { playlist ->
            if (playlist.id == id) playlist.copy(name = name.trim())
            else playlist.copy(items = playlist.items.map { item ->
                if (item.isPlaylist && item.id == id) item.copy(name = name.trim()) else item
            })
        }
    }

    suspend fun delete(id: String) = edit { all ->
        all.filter { it.id != id }.map { playlist ->
            playlist.copy(items = playlist.items.filterNot { it.isPlaylist && it.id == id })
        }
    }

    /** Puts [item] in the playlist, or takes it out if it is already there. */
    suspend fun toggle(id: String, item: PlaylistItem) = edit { all ->
        all.map { playlist ->
            when {
                playlist.id != id -> playlist
                playlist.items.any { it.key == item.key } ->
                    playlist.copy(items = playlist.items.filterNot { it.key == item.key })
                item.isPlaylist && all.wouldLoop(id, item.id) -> playlist
                else -> playlist.copy(items = playlist.items + item)
            }
        }
    }

    suspend fun recordWatched(titleKey: String, episodeKey: String, at: Long = System.currentTimeMillis()) {
        store().edit { preferences ->
            val history = readHistory(preferences[HISTORY])
            val plays = history[titleKey].orEmpty().filterNot { it.key == episodeKey } + PlaylistPlay(episodeKey, at)
            preferences[HISTORY] = historyAdapter.toJson(history + (titleKey to plays))
        }
    }

    private suspend fun edit(change: (List<Playlist>) -> List<Playlist>) {
        store().edit { preferences ->
            preferences[PLAYLISTS] = playlistsAdapter.toJson(change(readPlaylists(preferences[PLAYLISTS])))
        }
    }

    private fun readPlaylists(json: String?): List<Playlist> =
        json?.let { runCatching { playlistsAdapter.fromJson(it) }.getOrNull() }.orEmpty()

    private fun readHistory(json: String?): Map<String, List<PlaylistPlay>> =
        json?.let { runCatching { historyAdapter.fromJson(it) }.getOrNull() }.orEmpty()

    private companion object {
        const val FEATURE = "playlists"
        val PLAYLISTS: Preferences.Key<String> = stringPreferencesKey("playlists")
        val HISTORY: Preferences.Key<String> = stringPreferencesKey("watched")
    }
}
