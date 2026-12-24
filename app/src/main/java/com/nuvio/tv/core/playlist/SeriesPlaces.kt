package com.nuvio.tv.core.playlist

import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** The last episode of a series finished or zapped while following it, and when. */
data class SeriesPlace(val key: String, val at: Long)

/**
 * Where a series stands, the same from its page and from a playlist played in order. The place only moves when
 * the episode that comes next is finished or zapped: watching a later one for fun leaves it alone.
 */
object SeriesOrder {
    /** Every episode in order, without the specials. Those not out yet stay in: they are what comes next. */
    fun episodes(videos: List<Video>): List<Video> {
        val known = videos.filter { it.season != null && it.episode != null && it.available != false }
        return known.filter { (it.season ?: 0) > 0 }.ifEmpty { known }
            .distinctBy { it.season to it.episode }
            .sortedWith(compareBy({ it.season }, { it.episode }))
    }

    /** Position in [episodes] of what follows [lastKey]. After the last episode comes the first again. */
    fun nextIndex(episodes: List<Video>, lastKey: String?): Int {
        val last = lastKey?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 } ?: return 0
        return episodes.indexOfFirst {
            val season = it.season ?: 0
            season > last[0] || (season == last[0] && (it.episode ?: 0) > last[1])
        }.coerceAtLeast(0)
    }

    /**
     * Moves [place] past the episodes [watched] since, one after another. An episode watched before the place got
     * to it plays again. Without a place yet, it starts from the longest run of episodes already watched.
     */
    fun catchUp(episodes: List<Video>, place: SeriesPlace?, watched: Map<String, Long>): SeriesPlace? {
        if (episodes.isEmpty()) return place
        var current = place ?: startingPlace(episodes, watched) ?: return null
        repeat(episodes.size) {
            val index = nextIndex(episodes, current.key)
            val key = episodes[index].orderKey
            val at = watched[key] ?: return current
            // Starting over takes a later date, or episodes ticked together would go round for ever.
            if (at < current.at || (index == 0 && at == current.at)) return current
            current = SeriesPlace(key, at)
        }
        return current
    }

    private fun startingPlace(episodes: List<Video>, watched: Map<String, Long>): SeriesPlace? {
        val runs = mutableListOf<MutableList<String>>()
        var open = false
        episodes.forEach { episode ->
            val seen = episode.orderKey in watched
            if (seen && !open) runs += mutableListOf<String>()
            if (seen) runs.last() += episode.orderKey
            open = seen
        }
        val run = runs.maxByOrNull { it.size } ?: return null
        return SeriesPlace(run.last(), run.maxOf { watched.getValue(it) })
    }

    private val Video.orderKey: String get() = PlaylistDraw.episodeKey(season, episode)
}

@Singleton
class SeriesPlaces @Inject constructor(
    private val store: PlaylistStore,
    private val watchProgress: WatchProgressRepository,
    private val watchedItems: WatchedItemsPreferences
) {
    fun observe(type: String, id: String): Flow<SeriesPlace?> = store.observePlace(titleKey(type, id))

    /** Null when nothing of the series was watched yet. */
    suspend fun placeOf(type: String, id: String, videos: List<Video>): SeriesPlace? {
        val titleKey = titleKey(type, id)
        val saved = store.place(titleKey)
        val place = SeriesOrder.catchUp(SeriesOrder.episodes(videos), saved, watchedDates(id))
        if (place != null && place != saved) store.savePlace(titleKey, place)
        return place
    }

    /** [season] and [episode] was zapped from the page of its series. Moves on only if it was the one coming next. */
    suspend fun zap(type: String, id: String, videos: List<Video>, season: Int, episode: Int) {
        val place = placeOf(type, id, videos)
        val episodes = SeriesOrder.episodes(videos)
        val next = episodes.getOrNull(SeriesOrder.nextIndex(episodes, place?.key))
        if (place == null || (next?.season == season && next.episode == episode)) {
            moveTo(type, id, PlaylistDraw.episodeKey(season, episode))
        }
    }

    /** The series goes on from this very episode. */
    suspend fun resumeFrom(type: String, id: String, season: Int, episode: Int) =
        moveTo(type, id, PlaylistDraw.episodeKey(season, episode - 1))

    suspend fun moveTo(type: String, id: String, lastKey: String) =
        store.savePlace(titleKey(type, id), SeriesPlace(lastKey, System.currentTimeMillis()))

    private suspend fun watchedDates(id: String): Map<String, Long> = withTimeoutOrNull(HISTORY_TIMEOUT_MS) {
        val dates = mutableMapOf<String, Long>()
        watchedItems.getWatchedEpisodesWithTimestamps(id).first().forEach { (episode, at) ->
            dates[PlaylistDraw.episodeKey(episode.first, episode.second)] = at
        }
        watchProgress.getAllEpisodeProgress(id).first().forEach { (episode, progress) ->
            if (progress.isCompleted()) {
                val key = PlaylistDraw.episodeKey(episode.first, episode.second)
                dates[key] = maxOf(dates[key] ?: 0L, progress.lastWatched)
            }
        }
        dates
    }.orEmpty()

    private fun titleKey(type: String, id: String): String =
        "${type.lowercase().let { if (it == "tv") "series" else it }}:$id"

    private companion object {
        const val HISTORY_TIMEOUT_MS = 3_000L
    }
}
