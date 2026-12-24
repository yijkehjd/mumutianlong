package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect

/**
 * Game UI text is usually small, dim, outlined or gradient-filled. ML Kit's Chinese
 * recognizer is trained on printed documents and often returns zero lines on such
 * frames. These cheap pre-processing variants make the strokes readable without
 * changing the geometry: every result is scaled back to the original capture.
 */
object ImageBoost {

    /** Upscale + contrast/brightness stretch. Returns an ARGB_8888 bitmap. */
    fun contrast(src: Bitmap, scale: Float, contrast: Float, brightness: Float): Bitmap {
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val paint = Paint().apply {
            isAntiAlias = true
            isFilterBitmap = true
            colorFilter = ColorMatrixColorFilter(cm)
        }
        Canvas(out).drawBitmap(
            src,
            Rect(0, 0, src.width, src.height),
            Rect(0, 0, w, h),
            paint
        )
        return out
    }

    /** Upscale, convert to luminance and hard-threshold into black/white. */
    fun binarize(src: Bitmap, scale: Float, threshold: Int): Bitmap {
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        val n = w * h
        val px = IntArray(n)
        scaled.getPixels(px, 0, w, 0, 0, w, h)
        var i = 0
        while (i < n) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (r * 299 + g * 587 + b * 114) / 1000
            val v = if (lum >= threshold) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            px[i] = v
            i++
        }
        scaled.setPixels(px, 0, w, 0, 0, w, h)
        return scaled
    }

    /** Map a box detected on a scaled variant back to capture coordinates. */
    fun unscale(box: Rect, scale: Float, width: Int, height: Int): Rect {
        fun v(x: Int, max: Int): Int = (x / scale).toInt().coerceIn(0, max)
        return Rect(
            v(box.left, width), v(box.top, height),
            v(box.right, width), v(box.bottom, height)
        )
    }
}
