package com.nuvio.tv.domain.model

import androidx.compose.runtime.Immutable
import com.squareup.moshi.JsonClass

/** A home-made TV channel: films, series, and other playlists. */
@Immutable
@JsonClass(generateAdapter = true)
data class Playlist(
    val id: String,
    val name: String,
    val items: List<PlaylistItem> = emptyList(),
    /** Discovery: now and then the channel plays a title the playlist does not hold yet. */
    val discovery: Boolean = false
)

/** A film or a series, or a link to another playlist when [type] is [PLAYLIST_TYPE]. */
@Immutable
@JsonClass(generateAdapter = true)
data class PlaylistItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val addonBaseUrl: String? = null,
    /** Seasons of a series that never play from this playlist. */
    val hiddenSeasons: List<Int> = emptyList()
) {
    val key: String get() = "${type.lowercase()}:$id"
    val isPlaylist: Boolean get() = type == PLAYLIST_TYPE
    val isMovie: Boolean get() = type.equals("movie", ignoreCase = true)
    val isSeries: Boolean get() = !isPlaylist && !isMovie

    companion object {
        const val PLAYLIST_TYPE = "playlist"

        fun of(playlist: Playlist) = PlaylistItem(playlist.id, PLAYLIST_TYPE, playlist.name)
    }
}

/** One episode (or film) watched to the end from a playlist. */
@JsonClass(generateAdapter = true)
data class PlaylistPlay(
    val key: String,
    val at: Long
)

/** The playlists that hold the title [itemKey]. */
fun List<Playlist>.holding(itemKey: String): List<Playlist> =
    filter { playlist -> playlist.items.any { it.key == itemKey } }

/** Every film and series reachable from [rootId], nested playlists included, each only once. */
fun List<Playlist>.titlesOf(rootId: String): List<PlaylistItem> {
    val byId = associateBy { it.id }
    val seen = mutableSetOf<String>()
    val titles = linkedMapOf<String, PlaylistItem>()
    fun visit(id: String) {
        if (!seen.add(id)) return
        byId[id]?.items?.forEach { item ->
            if (item.isPlaylist) visit(item.id) else titles.getOrPut(item.key) { item }
        }
    }
    visit(rootId)
    return titles.values.toList()
}

/**
 * Adds the playlists [sent] by another device. One known here, by id or by name, is replaced; the others stay.
 * A playlist known by name keeps the id it has here, so playlists that contain it still find it.
 */
fun List<Playlist>.mergedWith(sent: List<Playlist>): List<Playlist> {
    val idHere = sent.associate { playlist ->
        val known = firstOrNull { it.id == playlist.id }
            ?: firstOrNull { it.name.trim().equals(playlist.name.trim(), ignoreCase = true) }
        playlist.id to (known?.id ?: playlist.id)
    }
    val arrived = sent.map { playlist ->
        playlist.copy(
            id = idHere.getValue(playlist.id),
            items = playlist.items.map { item -> if (item.isPlaylist) item.copy(id = idHere[item.id] ?: item.id) else item }
        )
    }.distinctBy { it.id }
    val arrivedById = arrived.associateBy { it.id }
    val knownIds = mapTo(mutableSetOf()) { it.id }
    return map { arrivedById[it.id] ?: it } + arrived.filterNot { it.id in knownIds }
}

/** Whether putting [childId] inside [parentId] would make a playlist contain itself. */
fun List<Playlist>.wouldLoop(parentId: String, childId: String): Boolean {
    if (parentId == childId) return true
    val byId = associateBy { it.id }
    val seen = mutableSetOf<String>()
    fun reaches(id: String): Boolean = seen.add(id) && byId[id]?.items.orEmpty().any {
        it.isPlaylist && (it.id == parentId || reaches(it.id))
    }
    return reaches(childId)
}
