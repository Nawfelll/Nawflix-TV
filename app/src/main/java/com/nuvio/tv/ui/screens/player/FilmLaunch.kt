package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.perf.NawflixPerformance
import kotlinx.coroutines.delay
import kotlin.math.exp

/**
 * One launch goes through two screens, the search for the video then the player. They share this
 * clock so the logo fills in one go.
 */
internal object LaunchClock {
    private const val FORGOTTEN_AFTER_MS = 2_000L
    private var startedAt = 0L
    private var seenAt = 0L
    private var filled = 0f

    /** When the launch on screen began. */
    fun join(now: Long = SystemClock.elapsedRealtime()): Long {
        if (startedAt == 0L || now - seenAt > FORGOTTEN_AFTER_MS) {
            startedAt = now
            filled = 0f
        }
        seenAt = now
        return startedAt
    }

    /** How far the logo is filled: quick at first, then ever slower, and never backwards. */
    fun fill(elapsedMs: Long, progress: Float?): Float {
        val gentle = .92f * (1f - exp(-elapsedMs.coerceAtLeast(0) / 3_500f))
        filled = maxOf(filled, gentle, progress?.coerceIn(0f, 1f) ?: 0f)
        return filled
    }

    /** The picture comes closer, very slowly. */
    fun zoom(elapsedMs: Long): Float = 1f + .06f * (1f - exp(-elapsedMs.coerceAtLeast(0) / 9_000f))
}

/** The picture of the film, its logo filling gently. Same sizes and curves as Nawflix Desktop. */
@Composable
internal fun FilmLaunch(
    artwork: String?,
    logo: String?,
    title: String?,
    message: String?,
    progress: Float?,
    /** The film is there: the logo ends full. */
    ready: Boolean
) {
    val startedAt = remember { LaunchClock.join() }
    var elapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime() - startedAt) }
    LaunchedEffect(Unit) {
        while (true) {
            // Light devices: a few steps a second are enough, the video needs the rest.
            if (NawflixPerformance.potato) delay(200)
            withFrameNanos {
                val now = SystemClock.elapsedRealtime()
                LaunchClock.join(now)
                elapsed = now - startedAt
            }
        }
    }
    val ending = animateFloatAsState(if (ready) 1f else 0f, tween(160), label = "launch-end")
    val fill = {
        val now = LaunchClock.fill(elapsed, progress)
        now + (1f - now) * ending.value
    }
    var logoMissing by remember(logo) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = artwork,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().then(
                if (NawflixPerformance.potato) Modifier else Modifier.graphicsLayer {
                    val zoom = LaunchClock.zoom(elapsed)
                    scaleX = zoom
                    scaleY = zoom
                }
            ),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopEnd
        )
        Box(Modifier.fillMaxSize().background(Shade))
        Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
            val logoUrl = logo?.takeIf { it.isNotBlank() && !logoMissing }
            if (logoUrl != null) {
                val size = Modifier.size(320.dp, 180.dp)
                AsyncImage(logoUrl, null, size.graphicsLayer { alpha = .25f }, contentScale = ContentScale.Fit, onError = { logoMissing = true })
                AsyncImage(logoUrl, null, size.filledTo(fill), contentScale = ContentScale.Fit)
            } else if (!title.isNullOrBlank()) {
                LaunchTitle(title, Modifier.graphicsLayer { alpha = .25f })
                LaunchTitle(title, Modifier.filledTo(fill))
            }
        }
        Crossfade(
            targetState = message?.takeIf { it.isNotBlank() },
            animationSpec = tween(260),
            label = "launch-message",
            modifier = Modifier.align(Alignment.Center).offset(y = 126.dp)
        ) { text ->
            Text(
                text = text.orEmpty(),
                color = Color.White.copy(alpha = .6f),
                textAlign = TextAlign.Center,
                maxLines = 2,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.widthIn(max = 620.dp).padding(horizontal = 24.dp)
            )
        }
    }
}

private val Shade = Brush.verticalGradient(
    listOf(
        Color.Black.copy(alpha = .3f),
        Color.Black.copy(alpha = .5f),
        Color.Black.copy(alpha = .65f),
        Color.Black.copy(alpha = .85f)
    )
)

private fun Modifier.filledTo(fill: () -> Float) = drawWithContent {
    clipRect(right = size.width * fill()) { this@drawWithContent.drawContent() }
}

@Composable
private fun LaunchTitle(title: String, modifier: Modifier) = Text(
    text = title,
    color = Color.White,
    textAlign = TextAlign.Center,
    maxLines = 2,
    fontSize = 40.sp,
    lineHeight = 46.sp,
    fontWeight = FontWeight.ExtraBold,
    modifier = modifier.widthIn(max = 640.dp)
)
