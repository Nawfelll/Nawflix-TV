package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** The colour the home takes from the film it shows. Read it while drawing only: it moves with every film. */
@Stable
class FilmTint(private val ground: Color) {
    private val shade = Animatable(ground)
    val color: Color get() = shade.value

    suspend fun follow(picture: Bitmap) {
        val film = withContext(Dispatchers.Default) { runCatching { mainColor(picture) }.getOrNull() } ?: return
        shade.animateTo(lerp(ground, film, .30f), tween(900))
    }
}

/** The colour that stands out, from a few points of the picture: greys and blacks hardly count. */
private fun mainColor(picture: Bitmap): Color? {
    val small = picture.scale(WIDE, HIGH)
    val points = IntArray(WIDE * HIGH)
    small.getPixels(points, 0, WIDE, 0, 0, WIDE, HIGH)
    if (small !== picture) small.recycle()
    var red = 0f
    var green = 0f
    var blue = 0f
    var weight = 0f
    for (point in points) {
        val r = (point shr 16 and 0xFF) / 255f
        val g = (point shr 8 and 0xFF) / 255f
        val b = (point and 0xFF) / 255f
        val light = max(r, max(g, b))
        val vivid = light - min(r, min(g, b))
        val counts = vivid * vivid + .002f * light
        red += r * counts
        green += g * counts
        blue += b * counts
        weight += counts
    }
    if (weight < .01f) return null
    // The picture was darkened for the words: its colour is brought back to a normal brightness.
    val brightest = max(red, max(green, blue)) / weight
    if (brightest <= 0f) return null
    val lift = .72f / brightest / weight
    return Color((red * lift).coerceIn(0f, 1f), (green * lift).coerceIn(0f, 1f), (blue * lift).coerceIn(0f, 1f))
}

private const val WIDE = 32
private const val HIGH = 18
