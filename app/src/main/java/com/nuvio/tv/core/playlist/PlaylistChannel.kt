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
    val episodeName: String?
) {
    val episodeKey: String
        get() = if (episode == null) PlaylistDraw.MOVIE_KEY else PlaylistDraw.episodeKey(season, episode)
}

/**
 * Plays a playlist like a TV channel, one episode after another, until the user leaves. The series is always
 * random. Its episode is random too, or the next one of that series when the channel plays in order.
 * It keeps its own history: the regular watch progress of a series is never touched.
 */
@Singleton
class PlaylistChannel @Inject constructor(
    private val store: PlaylistStore,
    private val metaRepository: MetaRepository
) {
    private class Session(val playlistId: String, val inOrder: Boolean) {
        @Volatile var pick: ChannelPick? = null
        @Volatile var recorded = false
        @Volatile var failures = 0

        /** Where each series stands, ahead of what is written to disk. */
        @Volatile var watchedInOrder: Map<String, String> = emptyMap()

        /** Episodes given up for this session only: they could not play, or were zapped with nothing else to show. */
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
        val advances = current.inOrder && pick.episode != null
        if (advances) current.watchedInOrder = current.watchedInOrder + (pick.title.key to pick.episodeKey)
        scope.launch {
            store.recordWatched(pick.title.key, pick.episodeKey)
            if (advances) store.recordInOrder(pick.title.key, pick.episodeKey)
        }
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
        val order = if (current.inOrder) store.lastInOrder() + current.watchedInOrder else emptyMap()
        val now = System.currentTimeMillis()
        val last = current.pick
        // The film that was just on is left out unless nothing else plays. In order, so is a series the user
        // zapped away from: it comes back later, on that same episode.
        val asideKey = last?.takeIf { it.episode == null || (current.inOrder && !current.recorded) }?.title?.key
        val (aside, others) = store.playlists.first().titlesOf(current.playlistId).partition { it.key == asideKey }
        for (titles in listOf(others, aside)) {
            if (titles === aside && last != null && !current.recorded) current.pass(last)
            val candidates = titles.toMutableList()
            while (candidates.isNotEmpty()) {
                val title = PlaylistDraw.title(candidates, history, now) ?: break
                val pick = meta(title)?.let { pickFrom(current, title, it, history[title.key].orEmpty(), order[title.key], now) }
                if (session !== current) return@withContext null
                if (pick != null) {
                    current.recorded = false
                    current.pick = pick
                    return@withContext pick
                }
                candidates.remove(title)
            }
        }
        null
    }
    private fun pickFrom(
        current: Session,
        title: PlaylistItem,
        meta: Meta,
        plays: List<PlaylistPlay>,
        lastInOrder: String?,
        now: Long
    ): ChannelPick? {
        if (title.isMovie) return ChannelPick(title, meta, meta.id, null, null, null)
        val video = if (current.inOrder) {
            PlaylistDraw.nextInOrder(meta.videos, title.hiddenSeasons, lastInOrder, current.passedOf(title.key))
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
    }
}
