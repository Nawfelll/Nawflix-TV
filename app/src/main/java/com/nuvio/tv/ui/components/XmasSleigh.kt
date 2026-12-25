package com.nuvio.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Filled, or drawn as a [line] of that width. */
private class Piece(val color: Color, val data: String, val line: Float = 0f)

private const val DRAWING_WIDTH = 126f
private const val DRAWING_HEIGHT = 47f
private const val DRAWING_TOP = -5f

/** Father Christmas, his sleigh and a reindeer. The same drawing is in the player of Nawflix Desktop. */
private val Drawing = listOf(
    Piece(Color(0xFF7E4F31), "M89 27 L84 33 L78 35", line = 2.6f),
    Piece(Color(0xFF7E4F31), "M103 27 L110 31 L114 36", line = 2.6f),
    Piece(Color(0xFFA46C45), "M91 27 L88 35 L82 39", line = 2.8f),
    Piece(Color(0xFFA46C45), "M101 27 L106 34 L112 39", line = 2.8f),
    Piece(Color(0xFFE3C196), "M110 6 Q105 3 105 -2 M107 2 L102 1 M113 5 Q112 0 116 -3 M113 1 L118 0", line = 1.5f),
    Piece(Color(0xFFA46C45), "M85 20 L81 16", line = 2.6f),
    Piece(Color(0xFFA46C45), "M84 22 Q85 17 92 17 L101 17 Q104 15 107 8 L114 10 Q112 20 107 26 Q101 30 91 28 Q84 27 84 22 Z"),
    Piece(Color(0xFFA46C45), "M106 9 Q107 4 113 4.5 Q118 5.5 122 9 Q123 12.5 119 13 Q112 14 107 12 Z"),
    Piece(Color(0xFF7E4F31), "M107 7 L102 5.5 L106 10 Z"),
    Piece(Color(0xFF2A1B16), "M112.5 7.8 a1.0 1.0 0 1 0 2.0 0 a1.0 1.0 0 1 0 -2.0 0 Z"),
    Piece(Color(0xFFD9364C), "M119.9 10.2 a2.1 2.1 0 1 0 4.2 0 a2.1 2.1 0 1 0 -4.2 0 Z"),
    Piece(Color(0xFFD9364C), "M105.5 13.5 L112 16.5", line = 2.4f),
    Piece(Color(0xFFF2C35B), "M108.4 18.4 a1.6 1.6 0 1 0 3.2 0 a1.6 1.6 0 1 0 -3.2 0 Z"),
    Piece(Color(0xFFF2C35B), "M54 18 Q78 25 106 15", line = 1.0f),
    Piece(Color(0xFFB98252), "M13 25 Q8 8 20 7 Q33 7 30 25 Z"),
    Piece(Color(0xFFF2C35B), "M15.5 10.5 Q21 13 27 10", line = 1.6f),
    Piece(Color(0xFFB98252), "M17.1 6.6 a3.4 3.4 0 1 0 6.8 0 a3.4 3.4 0 1 0 -6.8 0 Z"),
    Piece(Color(0xFFD9364C), "M29 27 Q28 13 38 12.5 Q49 13 49 27 Z"),
    Piece(Color(0xFFFFFFFF), "M39.5 14 L39.8 25", line = 2.4f),
    Piece(Color(0xFFD9364C), "M41 17.5 L50 19", line = 4.4f),
    Piece(Color(0xFFFFFFFF), "M50 17.2 L49.6 20.8", line = 2.2f),
    Piece(Color(0xFF2A1B16), "M50.7 19.2 a2.3 2.3 0 1 0 4.6 0 a2.3 2.3 0 1 0 -4.6 0 Z"),
    Piece(Color(0xFFF6C9A8), "M35.7 7.6 a4.8 4.8 0 1 0 9.6 0 a4.8 4.8 0 1 0 -9.6 0 Z"),
    Piece(Color(0xFFFFFFFF), "M35.4 7.6 Q35 17 41.5 17.6 Q47.6 17 46 8.6 Q43.5 11 41 10.2 Q38 10.8 35.4 7.6 Z"),
    Piece(Color(0xFF2A1B16), "M42.2 6.8 a0.8 0.8 0 1 0 1.6 0 a0.8 0.8 0 1 0 -1.6 0 Z"),
    Piece(Color(0xFFE8927C), "M44.2 8.4 a1.2 1.2 0 1 0 2.4 0 a1.2 1.2 0 1 0 -2.4 0 Z"),
    Piece(Color(0xFFD9364C), "M35 5.4 Q36 -2.6 42 -2.2 Q46 -1.6 46.4 5.4 Z"),
    Piece(Color(0xFFD9364C), "M39.5 -1 Q33 -2 31 4", line = 3.2f),
    Piece(Color(0xFFFFFFFF), "M35.4 4.4 L46 4.4", line = 3.0f),
    Piece(Color(0xFFFFFFFF), "M28.3 5.4 a2.3 2.3 0 1 0 4.6 0 a2.3 2.3 0 1 0 -4.6 0 Z"),
    Piece(Color(0xFFF2C35B), "M18 33 V40 M46 33 V40", line = 2.2f),
    Piece(Color(0xFFF2C35B), "M5 40.2 H58 Q68 40 66 31 Q65 28 62.5 29.5", line = 2.4f),
    Piece(Color(0xFFD9364C), "M6 15 Q3 34 20 35 H47 Q60 35 61 18 Q55 24 46 24 H25 Q15 24 13.5 14.5 Q12 9.5 8 11 Q6 12 6 15 Z"),
    Piece(Color(0xFFA8213A), "M6 25 Q8 34 20 35 H47 Q56 35 59.5 26 Q54 30.5 46 30.5 H22 Q11 30.5 6 25 Z"),
    Piece(Color(0xFFF2C35B), "M8.5 12.5 Q12 11.5 13.5 15 Q15.5 24 25 24 H46 Q55 24 61 18", line = 1.8f)
)

/** Height kept free above the bar for the sleigh, none outside the season. */
@Composable
fun xmasSleighRoom(): Dp = if (remember { isChristmasSeason() }) 20.dp else 0.dp

/**
 * Father Christmas on the progress bar, whenever it is on screen:
 * he moves with it. [barHeight] is the height of the bar drawn in the middle of this content.
 */
fun Modifier.xmasSleigh(shown: Boolean, progress: () -> Float, barHeight: Dp): Modifier = composed {
    if (!remember { isChristmasSeason() }) return@composed Modifier
    val fade = animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "sleigh")
    val pieces = remember { Drawing.map { it to PathParser().parsePathString(it.data).toPath() } }
    drawWithContent {
        drawContent()
        val alpha = fade.value
        if (alpha <= 0f) return@drawWithContent
        val scale = 32.dp.toPx() / DRAWING_HEIGHT
        val width = DRAWING_WIDTH * scale
        val left = (size.width * progress() - width / 2).coerceIn(0f, (size.width - width).coerceAtLeast(0f))
        val top = (size.height - barHeight.toPx()) / 2 + 1.dp.toPx() - DRAWING_HEIGHT * scale
        withTransform({
            translate(left, top)
            scale(scale, scale, pivot = Offset.Zero)
            translate(0f, -DRAWING_TOP)
        }) {
            pieces.forEach { (piece, path) ->
                val style = if (piece.line == 0f) Fill else Stroke(piece.line, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawPath(path, piece.color, alpha = alpha, style = style)
            }
        }
    }
}
