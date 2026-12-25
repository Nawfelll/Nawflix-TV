package com.nuvio.tv.ui.screens.player

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.tv.material3.Text
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.player.LocalTrailerPlayerPool
import com.nuvio.tv.data.trailer.TrailerPlaybackSource
import com.nuvio.tv.data.trailer.TrailerService
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.components.DarkGlass
import com.nuvio.tv.ui.components.TrailerPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** Like at the cinema: the trailer of a film never seen, before a film starts. Off unless turned on. */
object CinemaTrailers {
    private const val FILE = "nawflix_trailers"
    private const val KEY = "before_film"

    /** The recommended films, so films that were not seen. Filled by the home page. */
    @Volatile
    var films: List<MetaPreview> = emptyList()

    fun enabled(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun enable(context: Context, on: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
}

@HiltViewModel
class CinemaPreShowViewModel @Inject constructor(
    private val trailers: TrailerService,
    private val progress: WatchProgressRepository,
    private val party: PartyRepository
) : ViewModel() {
    /** A trailer to show before this film, null when it goes on from the middle, or when none is found. */
    suspend fun pick(playingId: String, fromBeginning: Boolean): Pair<String, TrailerPlaybackSource>? {
        if (party.state.value.party != null) return null
        if (!fromBeginning) {
            val seen = progress.getProgress(playingId).first()
            if (seen != null && !seen.isCompleted() && (seen.position > 0 || seen.progressPercentage > 0f)) return null
        }
        for (film in CinemaTrailers.films.filter { it.id != playingId }.shuffled().take(4)) {
            val year = film.releaseInfo?.take(4)
            val youtube = film.trailerYtIds.firstOrNull()
            val source = if (youtube != null) {
                trailers.getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=$youtube", film.name, year)
            } else {
                trailers.getTrailerPlaybackSource(film.name, year, film.id.removePrefix("tmdb:").takeIf { it.toIntOrNull() != null }, "movie", true)
            }
            if (source != null) return film.name to source
        }
        return null
    }
}

/** Shows the trailer when there is one to show, then [film]. */
@Composable
fun CinemaPreShow(
    contentType: String?,
    contentId: String?,
    fromBeginning: Boolean,
    backdrop: String?,
    logo: String?,
    title: String?,
    film: @Composable () -> Unit
) {
    val context = LocalContext.current
    var done by rememberSaveable {
        mutableStateOf(contentType != "movie" || contentId == null || !CinemaTrailers.enabled(context))
    }
    if (done || contentId == null) {
        film()
        return
    }
    val viewModel: CinemaPreShowViewModel = hiltViewModel()
    val pool = LocalTrailerPlayerPool.current
    var trailer by remember { mutableStateOf<Pair<String, TrailerPlaybackSource>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val keys = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        keys.requestFocus()
        // A trailer that takes too long to find is not worth waiting for.
        trailer = withTimeoutOrNull(8_000L) { runCatching { viewModel.pick(contentId, fromBeginning) }.getOrNull() }
        if (trailer == null) leaving = true
    }
    LaunchedEffect(leaving) {
        if (!leaving) return@LaunchedEffect
        // The player of the trailer lets go before the one of the film starts.
        if (trailer != null) {
            pool?.stop()
            delay(200)
        }
        done = true
    }
    BackHandler { leaving = true }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(keys)
            .onPreviewKeyEvent {
                val skips = it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter
                if (skips && it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0 && trailer != null) leaving = true
                skips
            }
            .focusable()
    ) {
        val found = trailer
        if (found == null) {
            FilmLaunch(backdrop, logo, title, message = null, progress = null, ready = false)
            return@Box
        }
        val (name, source) = found
        TrailerPlayer(
            trailerUrl = source.videoUrl,
            trailerAudioUrl = source.audioUrl,
            isPlaying = !leaving,
            onEnded = { leaving = true },
            onError = { leaving = true },
            modifier = Modifier.fillMaxSize()
        )
        Text(
            "Bientôt : $name   ·   OK pour passer",
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(40.dp)
                .background(DarkGlass.copy(alpha = .85f), RoundedCornerShape(50))
                .padding(horizontal = 18.dp, vertical = 9.dp)
        )
    }
}
