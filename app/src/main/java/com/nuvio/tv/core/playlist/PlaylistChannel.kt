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
 * Plays a playlist like a TV channel, one random episode after another, until the user leaves.
 * It keeps its own history: the regular watch progress of a series is never touched.
 */
@Singleton
class PlaylistChannel @Inject constructor(
    private val store: PlaylistStore,
    private val metaRepository: MetaRepository
) {
    private class Session(val playlistId: String) {
        @Volatile var pick: ChannelPick? = null
        @Volatile var recorded = false
        @Volatile var failures = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var session: Session? = null

    /** True when [videoId] is what the channel is showing now. */
    fun isShowing(videoId: String?): Boolean = videoId != null && session?.pick?.videoId == videoId

    /** Starts the channel. Null when nothing in the playlist can be played. */
    suspend fun start(playlistId: String): ChannelPick? {
        val started = Session(playlistId)
        session = started
        return draw(started).also { if (it == null) stop() }
    }

    suspend fun next(): ChannelPick? = session?.let { draw(it) }

    /** The last pick could not be played. Null once too many in a row failed. */
    suspend fun nextAfterFailure(): ChannelPick? {
        val current = session ?: return null
        current.failures++
        return if (current.failures >= MAX_FAILURES) null else draw(current)
    }

    /** The current pick was watched far enough to count: it will come back less often. */
    fun onWatched(videoId: String?) {
        val current = session ?: return
        val pick = current.pick?.takeIf { it.videoId == videoId } ?: return
        if (current.recorded) return
        current.recorded = true
        scope.launch { store.recordWatched(pick.title.key, pick.episodeKey) }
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
        val candidates = store.playlists.first().titlesOf(current.playlistId).toMutableList()
        // The film that was just on is left out, unless it is the only title.
        if (last?.episode == null && candidates.size > 1) candidates.removeAll { it.key == last?.title?.key }
        while (candidates.isNotEmpty()) {
            val title = PlaylistDraw.title(candidates, history, now) ?: break
            val pick = meta(title)?.let { meta -> pickFrom(title, meta, history[title.key].orEmpty(), last, now) }
            if (session !== current) return@withContext null
            if (pick != null) {
                current.recorded = false
                current.pick = pick
                return@withContext pick
            }
            candidates.remove(title)
        }
        null
    }

    private fun pickFrom(
        title: PlaylistItem,
        meta: Meta,
        plays: List<PlaylistPlay>,
        last: ChannelPick?,
        now: Long
    ): ChannelPick? {
        if (title.isMovie) return ChannelPick(title, meta, meta.id, null, null, null)
        val lastKey = last?.takeIf { it.title.key == title.key }?.episodeKey
        val video = PlaylistDraw.episode(meta.videos, plays, lastKey, now) ?: return null
        return ChannelPick(title, meta, video.id, video.season, video.episode, video.title)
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
