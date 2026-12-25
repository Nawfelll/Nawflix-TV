package com.nuvio.tv.core.playlist

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.PlaylistStore
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PlaylistItem
import com.nuvio.tv.domain.model.PlaylistPlay
import com.nuvio.tv.domain.model.titlesOf
import com.nuvio.tv.domain.repository.MetaRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** What the channel puts on next. */
data class ChannelPick(
    val title: PlaylistItem,
    val meta: Meta,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val episodeName: String?,
    /** A title the playlist did not hold, played in discovery mode. */
    val discovery: Boolean = false
) {
    val episodeKey: String
        get() = if (episode == null) PlaylistDraw.MOVIE_KEY else PlaylistDraw.episodeKey(season, episode)
}

/**
 * Plays a playlist like a TV channel, one episode after another, until the user leaves. The series is always
 * random. Its episode is random too, or the next one of that series when the channel plays in order.
 * It keeps its own history: the regular watch progress of a series is never touched. In order, it shares with
 * the page of the series the episode that comes next ([SeriesPlaces]).
 */
@Singleton
class PlaylistChannel @Inject constructor(
    private val store: PlaylistStore,
    private val places: SeriesPlaces,
    private val metaRepository: MetaRepository,
    private val extras: PlaylistExtras
) {
    private class Session(val playlistId: String, val inOrder: Boolean) {
        @Volatile var pick: ChannelPick? = null
        @Volatile var recorded = false
        @Volatile var failures = 0
        @Volatile var sinceDiscovery = 0

        /** Where each series stands, ahead of what is written to disk. */
        @Volatile var lastInOrder: Map<String, String> = emptyMap()

        /** Episodes given up for this session only: they could not play, or were left with nothing else to show. */
        @Volatile private var passed: Map<String, Set<String>> = emptyMap()

        fun pass(pick: ChannelPick) {
            passed = passed + (pick.title.key to passedOf(pick.title.key) + pick.episodeKey)
        }

        fun passedOf(titleKey: String): Set<String> = passed[titleKey].orEmpty()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var session: Session? = null

    /** True when [videoId] is what the channel is showing now. */
    fun isShowing(videoId: String?): Boolean = videoId != null && session?.pick?.videoId == videoId

    /** Starts the channel. Null when nothing in the playlist can be played. */
    suspend fun start(playlistId: String, inOrder: Boolean = false): ChannelPick? {
        val started = Session(playlistId, inOrder)
        session = started
        return draw(started).also { if (it == null) stop() }
    }

    suspend fun next(): ChannelPick? = session?.let { draw(it) }

    /** The last pick could not be played. Null once too many in a row failed. */
    suspend fun nextAfterFailure(): ChannelPick? {
        val current = session ?: return null
        current.failures++
        current.pick?.let(current::pass)
        return if (current.failures >= MAX_FAILURES) null else draw(current)
    }

    /** The current pick was watched far enough to count: it will come back less often. */
    fun onWatched(videoId: String?) {
        val current = session ?: return
        val pick = current.pick?.takeIf { it.videoId == videoId } ?: return
        if (current.recorded) return
        current.recorded = true
        scope.launch {
            // A discovery watched to the end stays in the playlist.
            if (pick.discovery && store.playlists.first().titlesOf(current.playlistId).none { it.key == pick.title.key }) {
                store.toggle(current.playlistId, pick.title)
            }
            store.recordWatched(pick.title.key, pick.episodeKey)
        }
        if (current.inOrder && pick.episode != null) moveOn(current, pick)
    }

    /**
     * The user does not want this one. In order it is passed for good and the series goes on after it; a film, or an
     * episode at random, comes back less often, as if watched. Leaving with [next] alone changes nothing.
     */
    fun onZapped(videoId: String?) {
        val current = session ?: return
        val pick = current.pick?.takeIf { it.videoId == videoId } ?: return
        if (current.recorded) return
        if (pick.discovery) scope.launch { store.refuse(pick.title.key) }
        else if (current.inOrder && pick.episode != null) moveOn(current, pick)
        else scope.launch { store.recordWatched(pick.title.key, pick.episodeKey) }
    }

    private fun moveOn(current: Session, pick: ChannelPick) {
        current.lastInOrder = current.lastInOrder + (pick.title.key to pick.episodeKey)
        scope.launch { places.moveTo(pick.title.type, pick.meta.id, pick.episodeKey) }
    }

    /** The current pick really plays, so earlier failures no longer matter. */
    fun onPlaying(videoId: String?) {
        if (isShowing(videoId)) session?.failures = 0
    }

    fun stop() {
        session = null
    }

    private suspend fun draw(current: Session): ChannelPick? = withContext(Dispatchers.IO) {
        val history = store.history()
        val now = System.currentTimeMillis()
        val last = current.pick
        // The film that was just on is left out unless nothing else plays. In order, so is a series the user
        // left before the end of its episode: it comes back later.
        val asideKey = last?.takeIf { it.episode == null || (current.inOrder && !current.recorded) }?.title?.key
        val (aside, others) = store.playlists.first().titlesOf(current.playlistId).partition { it.key == asideKey }
        val discovery = store.playlists.first().any { it.id == current.playlistId && it.discovery }
        if (discovery && current.sinceDiscovery >= DISCOVERY_EVERY) {
            val found = discover(current)
            if (session !== current) return@withContext null
            if (found != null) {
                current.sinceDiscovery = 0
                current.recorded = false
                current.pick = found
                return@withContext found
            }
        }
        for (titles in listOf(others, aside)) {
            if (titles === aside && last != null && !current.recorded) current.pass(last)
            val candidates = titles.toMutableList()
            while (candidates.isNotEmpty()) {
                val title = PlaylistDraw.title(candidates, history, now) ?: break
                val pick = meta(title)?.let { pickFrom(current, title, it, history[title.key].orEmpty(), now) }
                if (session !== current) return@withContext null
                if (pick != null) {
                    current.sinceDiscovery++
                    current.recorded = false
                    current.pick = pick
                    return@withContext pick
                }
                candidates.remove(title)
            }
        }
        null
    }

    /** A new title, from its beginning: the film, or the first episode of the series. */
    private suspend fun discover(current: Session): ChannelPick? {
        for (preview in extras.suggest(current.playlistId).shuffled().take(3)) {
            val title = preview.toExtraItem()
            if (current.passedOf(title.key).isNotEmpty()) continue
            val meta = meta(title) ?: continue
            if (title.isMovie) return ChannelPick(title, meta, meta.id, null, null, null, discovery = true)
            val first = PlaylistDraw.nextInOrder(meta.videos, emptyList(), null) ?: continue
            return ChannelPick(title, meta, first.id, first.season, first.episode, first.title, discovery = true)
        }
        return null
    }

    private suspend fun pickFrom(
        current: Session,
        title: PlaylistItem,
        meta: Meta,
        plays: List<PlaylistPlay>,
        now: Long
    ): ChannelPick? {
        if (title.isMovie) return ChannelPick(title, meta, meta.id, null, null, null)
        val video = if (current.inOrder) {
            val last = current.lastInOrder[title.key] ?: places.placeOf(title.type, meta.id, meta.videos)?.key
            PlaylistDraw.nextInOrder(meta.videos, title.hiddenSeasons, last, current.passedOf(title.key))
        } else {
            val justOn = current.pick?.takeIf { it.title.key == title.key }?.episodeKey
            PlaylistDraw.episode(meta.videos, plays, justOn, now, hiddenSeasons = title.hiddenSeasons)
        } ?: return null
        return ChannelPick(title, meta, video.id, video.season, video.episode, video.title)
    }

    /** Seasons of a series with their number of episodes, or null when the series cannot be read. */
    suspend fun seasons(title: PlaylistItem): Map<Int, Int>? = withContext(Dispatchers.IO) {
        meta(title)?.let { meta ->
            PlaylistDraw.pool(meta.videos).mapNotNull { it.season }.groupingBy { it }.eachCount().toList().sortedBy { it.first }.toMap()
        }
    }

    private suspend fun meta(title: PlaylistItem): Meta? = withTimeoutOrNull(META_TIMEOUT_MS) {
        val result = metaRepository.getMetaFromAllAddons(title.type, title.id, title.addonBaseUrl)
            .first { it !is NetworkResult.Loading }
        (result as? NetworkResult.Success)?.data
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Access {
        fun playlistChannel(): PlaylistChannel
    }

    private companion object {
        const val META_TIMEOUT_MS = 15_000L
        const val MAX_FAILURES = 5
        const val DISCOVERY_EVERY = 4
    }
}
