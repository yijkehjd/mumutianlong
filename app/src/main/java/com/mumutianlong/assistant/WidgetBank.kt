package com.mumutianlong.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.sqrt

/**
 * v7.0 widget-level recognition.
 *
 * The game's UI text uses custom TTF art fonts, so OCR reads 0 lines.
 * Every button, however, is a fixed NGUI bitmap captured from real 1280x720
 * frames (assets/widgets). We locate them with normalized cross-correlation
 * in a tiny 3x3 window around their measured coordinates, which is both
 * precise and very cheap (9 x 576 multiply-adds per widget per frame).
 *
 * Thresholds calibrated on 20 real frames: positive = 1.00, hardest
 * negative = 0.76, so 0.80 separates cleanly. Green NPC buttons vary in
 * text, hence their lower threshold 0.70 (verified 0.78~1.00 across
 * different dialogs).
 */
object WidgetBank {

    data class Pos(val x: Int, val y: Int, val w: Int, val h: Int)

    /** Measured on real frames; see _day2/make_widgets.py. */
    private val POS = mapOf(
        "join"         to Pos(400, 200, 80, 36),
        "go"           to Pos(770, 472, 110, 44),
        "match"        to Pos(508, 472, 110, 44),
        "cancel"       to Pos(508, 472, 110, 44),
        "confirm"      to Pos(770, 472, 110, 44),
        "buy_ok"       to Pos(640, 462, 120, 40),
        "submit"       to Pos(640, 551, 120, 40),
        "complete"     to Pos(974, 510, 130, 50),
        "zhizun"       to Pos(1067, 610, 150, 44),
        "claim"        to Pos(1067, 610, 160, 56),
        "challenge"    to Pos(973, 614, 150, 44),
        "gift_use"     to Pos(890, 510, 120, 40),
        "shop_buy"     to Pos(1110, 423, 70, 26),
        "lottery"      to Pos(640, 345, 100, 100),
        "need_tag"     to Pos(833, 380, 60, 50),
        "close_reward" to Pos(988, 285, 50, 50),
        "close_npc"    to Pos(1062, 267, 50, 50),
        "close_panel"  to Pos(1218, 80, 44, 44),
        "green_npc"    to Pos(596, 390, 200, 44),
        "daily_tab"    to Pos(225, 95, 130, 34)
    )

    private const val N = 24
    private const val JITTER = 3
    /** General widget threshold; 0.76 was the worst cross-frame negative. */
    const val TH = 0.80
    /** Green NPC dialog buttons change text: verified 0.78~1.00. */
    const val TH_GREEN = 0.70
    /** Card icon templates: correct cross-frame hits >= 0.93, look-alikes <= 0.82. */
    /** 实机重排帧上正样本多在 0.78~0.85；0.86 会整屏漏识别（v7.1 白滚 10 次）。 */
    const val TH_ICON = 0.80

    private class Tpl(val v: DoubleArray, val norm: Double)

    private var tpls: Map<String, Tpl> = emptyMap()
    private var icons: Map<String, Tpl> = emptyMap()
    val count: Int get() = tpls.size
    val iconCount: Int get() = icons.size

    /** Card icon -> activity name (rebuilt from real frames, _day2/make_icons.py). */
    private val ICON_NAME = mapOf(
        "daily" to "每日任务", "mazei" to "夺宝马贼", "shaoshi" to "决战少室山",
        "xuanshang" to "武林悬赏令", "yanziwu" to "燕子坞", "piaomiao" to "缥缈峰",
        "fanzei" to "反贼入侵", "laosanhuan" to "老三环", "sijue" to "四绝庄",
        "hero" to "英雄副本", "hero_piaomiao" to "英雄副本",
        "hero_piaomiao_v2" to "英雄副本",
        "banghui" to "帮会任务", "jianghu" to "江湖历练",
        "fenjin" to "分金定穴", "yuanwang" to "一千零一个愿望",
        "tianque" to "天阙争锋", "tianming" to "天命四绝庄"
    )
    /** Icon boxes start at these x; top = join-row centre - 40 (v7.1 real-frame calibration). */
    private val ICON_COL_X = intArrayOf(155, 480)
    private const val ICON_BOX = 75
    private const val ICON_TOP_OFFSET = 40

    fun init(ctx: Context) {
        val out = HashMap<String, Tpl>()
        for ((name, p) in POS) {
            try {
                val bmp = ctx.assets.open("widgets/$name.png").use { BitmapFactory.decodeStream(it) }
                    ?: continue
                val s = Bitmap.createScaledBitmap(bmp, N, N, true)
                val v = DoubleArray(N * N)
                var mean = 0.0
                for (y in 0 until N) for (x in 0 until N) {
                    val c = s.getPixel(x, y)
                    val lum = ((c shr 16) and 0xFF) * 0.299 +
                        ((c shr 8) and 0xFF) * 0.587 + (c and 0xFF) * 0.114
                    v[y * N + x] = lum; mean += lum
                }
                mean /= v.size
                var norm = 0.0
                for (i in v.indices) { v[i] -= mean; norm += v[i] * v[i] }
                norm = sqrt(norm)
                if (norm >= 1.0) out[name] = Tpl(v, norm)
                if (s !== bmp) s.recycle()
                bmp.recycle()
            } catch (_: Exception) {}
        }
        tpls = out

        val ico = HashMap<String, Tpl>()
        val names = try { ctx.assets.list("icons")?.filter { it.endsWith(".png") }?.sorted() }
        catch (_: Exception) { null }.orEmpty()
        for (f in names) {
            try {
                val bmp = ctx.assets.open("icons/$f").use { BitmapFactory.decodeStream(it) } ?: continue
                val s = Bitmap.createScaledBitmap(bmp, N, N, true)
                val v = DoubleArray(N * N)
                var mean = 0.0
                for (y in 0 until N) for (x in 0 until N) {
                    val c = s.getPixel(x, y)
                    val lum = ((c shr 16) and 0xFF) * 0.299 +
                        ((c shr 8) and 0xFF) * 0.587 + (c and 0xFF) * 0.114
                    v[y * N + x] = lum; mean += lum
                }
                mean /= v.size
                var norm = 0.0
                for (i in v.indices) { v[i] -= mean; norm += v[i] * v[i] }
                norm = sqrt(norm)
                if (norm >= 1.0) ico[f.removeSuffix(".png")] = Tpl(v, norm)
                if (s !== bmp) s.recycle()
                bmp.recycle()
            } catch (_: Exception) {}
        }
        icons = ico
    }

    /** Hardware bitmaps cannot be read pixel by pixel. Caller keeps this for a whole frame. */
    fun soft(b: Bitmap): Bitmap = try {
        if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
    } catch (_: Exception) { b }

    private fun vector(b: Bitmap, x: Int, y: Int, w: Int, h: Int): DoubleArray? {
        if (x < 0 || y < 0 || x + w > b.width || y + h > b.height) return null
        return try {
            val crop = Bitmap.createBitmap(b, x, y, w, h)
            val s = Bitmap.createScaledBitmap(crop, N, N, true)
            val v = DoubleArray(N * N)
            var mean = 0.0
            for (py in 0 until N) for (px in 0 until N) {
                val c = s.getPixel(px, py)
                val lum = ((c shr 16) and 0xFF) * 0.299 +
                    ((c shr 8) and 0xFF) * 0.587 + (c and 0xFF) * 0.114
                v[py * N + px] = lum; mean += lum
            }
            mean /= v.size
            for (i in v.indices) v[i] -= mean
            s.recycle(); crop.recycle()
            v
        } catch (_: Exception) { null }
    }

    private fun ncc(a: DoubleArray, t: Tpl): Double {
        var dot = 0.0; var na = 0.0
        for (i in a.indices) { dot += a[i] * t.v[i]; na += a[i] * a[i] }
        na = sqrt(na)
        return if (na < 1.0) 0.0 else dot / (na * t.norm)
    }

    /** Best NCC in a 3x3 window around the measured centre. */
    fun score(name: String, b: Bitmap): Double {
        val t = tpls[name] ?: return 0.0
        val p = POS[name] ?: return 0.0
        var best = 0.0
        var dx = -JITTER
        while (dx <= JITTER) {
            var dy = -JITTER
            while (dy <= JITTER) {
                val v = vector(b, p.x - p.w / 2 + dx, p.y - p.h / 2 + dy, p.w, p.h)
                if (v != null) {
                    val s = ncc(v, t)
                    if (s > best) best = s
                }
                dy += JITTER
            }
            dx += JITTER
        }
        return best
    }

    fun hit(name: String, b: Bitmap, th: Double = TH): Boolean = score(name, b) >= th

    /** Colour ratio in a small box; step keeps it cheap on the hot loop. */
    fun ratio(b: Bitmap, cx: Int, cy: Int, w: Int, h: Int, kind: Char, step: Int = 4): Double {
        val x0 = (cx - w / 2).coerceAtLeast(0)
        val y0 = (cy - h / 2).coerceAtLeast(0)
        val x1 = (cx + w / 2).coerceAtMost(b.width)
        val y1 = (cy + h / 2).coerceAtMost(b.height)
        var n = 0; var hits = 0
        try {
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val c = b.getPixel(x, y)
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val bl = c and 0xFF
                    val ok = when (kind) {
                        'g' -> r > 150 && g > 90 && r > g + 20 && g > bl + 20 && r > bl + 60
                        'r' -> r > 130 && r > g * 1.6 && r > bl * 1.6
                        'n' -> g > 110 && g > r * 1.05 && g > bl * 1.3 && r > bl + 20
                        'b' -> r > 175 && g > 140 && bl > 95 && r >= g && g >= bl - 8
                        'w' -> r > 210 && g > 210 && bl > 210
                        'd' -> r + g + bl < 180
                        else -> false
                    }
                    if (ok) hits++
                    n++
                    x += step
                }
                y += step
            }
        } catch (_: Exception) { return 0.0 }
        return if (n == 0) 0.0 else hits * 1.0 / n
    }

    /** Gold 「参加」 / red 「已完成」 rows; y scans continuously so scroll mid-states work. */
    data class JoinRow(val col: Int, val y: Int, val gold: Double, val red: Double) {
        val done: Boolean get() = red > 0.10
        val joinable: Boolean get() = gold > 0.45 && !done
    }

    fun joinRows(b: Bitmap): List<JoinRow> {
        val out = ArrayList<JoinRow>()
        for (col in 0..1) {
            val x = UiCalibration.JOIN_COL_X[col]
            val seg = ArrayList<Int>()
            fun flush() {
                if (seg.isEmpty()) return
                val cy = (seg.first() + seg.last()) / 2
                out.add(JoinRow(col, cy, ratio(b, x, cy, 80, 36, 'g', 4),
                    ratio(b, x, cy, 80, 36, 'r', 4)))
                seg.clear()
            }
            var y = 160
            while (y <= 580) {
                val g = ratio(b, x, y, 80, 36, 'g', 4)
                // 「已完成」cards wear a red stamp on the very same plaque;
                // keep them as rows so a finished task is skipped instantly
                // instead of scrolling the whole list for nothing.
                val r = if (g <= 0.45) ratio(b, x, y, 80, 36, 'r', 4) else 0.0
                if (g > 0.45 || r > 0.10) {
                    if (seg.isNotEmpty() && y - seg.last() > 8) flush()
                    seg.add(y)
                } else flush()
                y += 4
            }
            flush()
        }
        return out.sortedWith(compareBy({ it.y }, { it.col }))
    }

    /**
     * Name of the card on a given gold/red-button row. The full 75px icon sits
     * at (join-row centre - 40); v7.0 used -75 and only captured the card's top
     * border plus half the icon, which misread 帮会任务 as 每日任务.
     */
    fun cardName(b: Bitmap, col: Int, joinY: Int): Pair<String, Double> {
        val v = vector(b, ICON_COL_X[col], joinY - ICON_TOP_OFFSET, ICON_BOX, ICON_BOX)
            ?: return "" to 0.0
        var best = 0.0
        var name = ""
        for ((k, t) in icons) {
            val s = ncc(v, t)
            if (s > best) { best = s; name = ICON_NAME[k] ?: k }
        }
        return name to best
    }

    /**
     * The red 「需要」tag on the shop item to buy. Returns (col,row,score).
     * Calibrated on 3 real shop frames: target cell red ratio 0.41~0.55,
     * every other cell <= 0.17, so 0.30 separates cleanly. A colour ratio
     * is used instead of a template because the icon behind the tag changes
     * every round while the red triangle stays identical.
     */
    fun needTag(b: Bitmap): Triple<Int, Int, Double>? {
        val xs = intArrayOf(447, 833)
        val ys = intArrayOf(160, 270, 380, 495)
        var best: Triple<Int, Int, Double>? = null
        for (ci in 0..1) for (ri in 0..3) {
            val s = ratio(b, xs[ci], ys[ri], 44, 44, 'r', 2)
            if (s >= 0.30 && (best == null || s > best!!.third)) best = Triple(ci, ri, s)
        }
        return best
    }
}
