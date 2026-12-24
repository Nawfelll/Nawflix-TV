package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import coil3.size.Size
import coil3.transform.Transformation

/**
 * Bakes the home screen's contrast gradients into the backdrop bitmap, once, at decode time.
 *
 * Drawing two full-screen translucent gradients over a full-screen image every frame is what saturates
 * the GPU of a low-end TV (the screen is blended 5+ times). With the scrim baked in, the GPU draws a
 * single opaque image. The bitmap is also capped to [maxWidth] and can use RGB565 to halve its memory.
 */
class CinemaScrimTransformation(
    private val maxWidth: Int,
    private val rgb565: Boolean
) : Transformation() {

    override val cacheKey: String = "cinema_scrim_v4_${maxWidth}_$rgb565"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val outW = minOf(input.width, maxWidth)
        val outH = (input.height.toLong() * outW / input.width).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(
            outW, outH, if (rgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(input, Rect(0, 0, input.width, input.height), Rect(0, 0, outW, outH), imagePaint)

        canvas.drawBitmap(scrim, null, Rect(0, 0, outW, outH), imagePaint)
        return out
    }
}

/**
 * Every gradient of the scrim flattened into one small translucent image, shared by all the films.
 * Stretching it costs a single pass per backdrop; computing the gradients at full size cost four,
 * and half a second of CPU at startup.
 */
private val scrim: Bitmap by lazy {
    Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).also { mask ->
        val canvas = Canvas(mask)
        val w = mask.width.toFloat()
        val h = mask.height.toFloat()
        val shadePaint = Paint()

        // Centred layout: an even veil, darker behind the title in the middle, and on the edges for the arrows.
        canvas.drawColor(black(.28f))
        shadePaint.shader = RadialGradient(
            w * .5f, h * .45f, w * .42f,
            intArrayOf(black(.55f), black(.38f), 0x00000000),
            floatArrayOf(0f, .55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, shadePaint)
        shadePaint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(black(.45f), 0x00000000, 0x00000000, black(.45f)),
            floatArrayOf(0f, .2f, .8f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, shadePaint)

        // Top-to-bottom: light veil under the top bar, then melts into the page colour behind the shelves.
        shadePaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(black(.45f), 0x00000000, black(.18f), 0xD208090C.toInt(), 0xFF08090C.toInt()),
            floatArrayOf(0f, .36f, .56f, .78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, shadePaint)
    }
}

private fun black(alpha: Float): Int = ((alpha * 255f + .5f).toInt() shl 24)
