package com.mumutianlong.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.sqrt

/**
 * Template matching against the real 1280x720 game UI.
 *
 * The game uses custom TTF art fonts (FZLTH/STXINGKA), so ML Kit reads ZERO lines
 * on every real frame. Icons, however, are fixed bitmaps on each activity card.
 * We cut 13 exact icons from captured frames (assets/icons/*.png, 24x24 grayscale)
 * and locate them with normalized cross-correlation while the list scrolls.
 *
 * This is the ONLY way the engine knows WHICH card is on screen.
 */
class IconMatcher(ctx: Context) {

    data class Hit(val icon: String, val name: String, val col: Int, val y: Int, val score: Double)

    private data class Tpl(val icon: String, val name: String, val v: DoubleArray, val norm: Double)

    companion object {
        const val BOX = 75
        const val N = 24
        const val MIN_SCORE = 0.72
        /** Search window around each calibrated row, step 4px: scroll is continuous. */
        const val ROW_SPAN = 34
        const val ROW_STEP = 4

        private val NAME_OF = mapOf(
            "mazei" to "夺宝马贼",
            "daily" to "每日任务",
            "shaoshi" to "决战少室山",
            "xuanshang" to "武林悬赏令",
            "fanzei" to "反贼入侵",
            "yanziwu" to "燕子坞",
            "sijue" to "四绝庄",
            "laosanhuan" to "老三环",
            "piaomiao" to "缥缈峰",
            "hero_piaomiao" to "英雄副本",
            "banghui" to "帮会任务",
            "tianque" to "天阙争锋",
            "tianming" to "天命四绝庄"
        )

        /** Today's hero slot is 英雄缥缈峰; the slot rotates daily (see TaskFlows.HERO_CANDIDATES). */
        fun isHeroSlot(name: String) = name == "英雄副本" || name.startsWith("英雄")

        fun displayName(icon: String): String = NAME_OF[icon] ?: icon
    }

    private val tpls: List<Tpl> = load(ctx)

    val templateCount: Int get() = tpls.size

    private fun load(ctx: Context): List<Tpl> {
        val out = ArrayList<Tpl>()
        val names = try { ctx.assets.list("icons")?.filter { it.endsWith(".png") }?.sorted() }
        catch (_: Exception) { null }.orEmpty()
        for (f in names) {
            try {
                val bmp = ctx.assets.open("icons/$f").use { BitmapFactory.decodeStream(it) } ?: continue
                val scaled = Bitmap.createScaledBitmap(bmp, N, N, true)
                val v = DoubleArray(N * N)
                var mean = 0.0
                for (y in 0 until N) for (x in 0 until N) {
                    val c = scaled.getPixel(x, y)
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val bl = c and 0xFF
                    val lum = (r * 0.299 + g * 0.587 + bl * 0.114)
                    v[y * N + x] = lum; mean += lum
                }
                mean /= v.size
                var norm = 0.0
                for (i in v.indices) { v[i] -= mean; norm += v[i] * v[i] }
                norm = sqrt(norm)
                if (norm < 1.0) continue
                val icon = f.removeSuffix(".png")
                out.add(Tpl(icon, displayName(icon), v, norm))
                if (scaled !== bmp) scaled.recycle()
                bmp.recycle()
            } catch (_: Exception) {}
        }
        return out
    }

    private fun software(b: Bitmap): Bitmap = try {
        if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
    } catch (_: Exception) { b }

    /** Grayscale 24x24 normalized vector for one candidate icon box. */
    private fun vector(b: Bitmap, x: Int, y: Int): Pair<DoubleArray, Double>? {
        if (x < 0 || y < 0 || x + BOX > b.width || y + BOX > b.height) return null
        return try {
            val crop = Bitmap.createBitmap(b, x, y, BOX, BOX)
            val s = Bitmap.createScaledBitmap(crop, N, N, true)
            val v = DoubleArray(N * N)
            var mean = 0.0
            for (py in 0 until N) for (px in 0 until N) {
                val c = s.getPixel(px, py)
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val bl = c and 0xFF
                val lum = r * 0.299 + g * 0.587 + bl * 0.114
                v[py * N + px] = lum; mean += lum
            }
            mean /= v.size
            var norm = 0.0
            for (i in v.indices) { v[i] -= mean; norm += v[i] * v[i] }
            s.recycle(); crop.recycle()
            if (norm < 1.0) null else v to sqrt(norm)
        } catch (_: Exception) { null }
    }

    private fun score(a: DoubleArray, an: Double, t: Tpl): Double {
        var dot = 0.0
        for (i in a.indices) dot += a[i] * t.v[i]
        return dot / (an * t.norm)
    }

    /**
     * Scans both icon columns around the 4 calibrated row positions.
     * Returns the best hit per (icon, column); ~2*4*18*13*576 ops ≈ fast enough per frame.
     */
    fun find(bitmap: Bitmap): List<Hit> {
        val b = software(bitmap)
        val best = HashMap<String, Hit>()
        try {
            for (col in 0..1) {
                val x = UiCalibration.ICON_COL_X[col]
                for (rowY in UiCalibration.ICON_ROW_Y) {
                    var y = rowY - ROW_SPAN
                    while (y <= rowY + ROW_SPAN) {
                        val pair = vector(b, x, y)
                        if (pair == null) { y += ROW_STEP; continue }
                        val v = pair.first; val n = pair.second
                        for (t in tpls) {
                            val s = score(v, n, t)
                            val key = "${t.icon}@$col"
                            val old = best[key]
                            if (s >= MIN_SCORE && (old == null || s > old.score)) {
                                best[key] = Hit(t.icon, t.name, col, y, s)
                            }
                        }
                        y += ROW_STEP
                    }
                }
            }
        } finally { if (b !== bitmap) b.recycle() }
        return best.values.sortedWith(compareBy({ it.y }, { it.col }))
    }
}
