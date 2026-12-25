package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.playlist.SeriesPlace
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.Playlist
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.PlaylistPlay
import com.nuvio.tv.domain.model.mergedWith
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

    private val orderAdapter by lazy {
        moshi.adapter<Map<String, String>>(
            Types.newParameterizedType(Map::class.java, String::class.java, String::class.java)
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

    /** Where a series stands, by title. */
    suspend fun place(titleKey: String): SeriesPlace? = readOrder(store().data.first()[ORDER])[titleKey]?.let(::readPlace)

    fun observePlace(titleKey: String): Flow<SeriesPlace?> = profileManager.activeProfileId
        .flatMapLatest { profileId -> factory.get(profileId, FEATURE).data }
        .map { it[ORDER] }
        .distinctUntilChanged()
        .map { readOrder(it)[titleKey]?.let(::readPlace) }
        .distinctUntilChanged()

    suspend fun savePlace(titleKey: String, place: SeriesPlace) {
        store().edit { it[ORDER] = orderAdapter.toJson(readOrder(it[ORDER]) + (titleKey to "${place.key}@${place.at}")) }
    }

    /** Version 2.0.0 wrote no date. */
    private fun readPlace(saved: String) =
        SeriesPlace(saved.substringBefore('@'), saved.substringAfter('@', "").toLongOrNull() ?: 0L)

    suspend fun setHiddenSeasons(id: String, itemKey: String, seasons: List<Int>) = edit { all ->
        all.map { playlist ->
            if (playlist.id != id) playlist
            else playlist.copy(items = playlist.items.map { if (it.key == itemKey) it.copy(hiddenSeasons = seasons) else it })
        }
    }

    suspend fun setDiscovery(id: String, on: Boolean) = edit { all ->
        all.map { if (it.id == id) it.copy(discovery = on) else it }
    }

    /** Titles the user said were not for them, never proposed again. */
    suspend fun refused(): Set<String> = store().data.first()[REFUSED].orEmpty()

    suspend fun refuse(titleKey: String) {
        store().edit { it[REFUSED] = it[REFUSED].orEmpty() + titleKey.lowercase() }
    }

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

    /** Takes in the playlists sent by a computer. False when [json] is not a list of playlists. */
    suspend fun receive(json: String): Boolean {
        val sent = runCatching { playlistsAdapter.fromJson(json) }.getOrNull() ?: return false
        edit { it.mergedWith(sent) }
        return true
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
            val saved = preferences[PLAYLISTS]
            val known = parsePlaylists(saved)
            // Never write over playlists this version cannot read: they are kept aside.
            if (known == null && saved != null) preferences[UNREADABLE] = saved
            preferences[PLAYLISTS] = playlistsAdapter.toJson(change(known.orEmpty()))
        }
    }

    private fun readPlaylists(json: String?): List<Playlist> = parsePlaylists(json).orEmpty()

    private fun parsePlaylists(json: String?): List<Playlist>? =
        json?.let { runCatching { playlistsAdapter.fromJson(it) }.getOrNull() }

    private fun readHistory(json: String?): Map<String, List<PlaylistPlay>> =
        json?.let { runCatching { historyAdapter.fromJson(it) }.getOrNull() }.orEmpty()

    private fun readOrder(json: String?): Map<String, String> =
        json?.let { runCatching { orderAdapter.fromJson(it) }.getOrNull() }.orEmpty()

    private companion object {
        const val FEATURE = "playlists"
        val PLAYLISTS: Preferences.Key<String> = stringPreferencesKey("playlists")
        val UNREADABLE: Preferences.Key<String> = stringPreferencesKey("playlists_unreadable")
        val HISTORY: Preferences.Key<String> = stringPreferencesKey("watched")
        val ORDER: Preferences.Key<String> = stringPreferencesKey("order")
        val REFUSED: Preferences.Key<Set<String>> = stringSetPreferencesKey("extras_refused")
    }
}
