package com.mumutianlong.assistant

import android.graphics.Bitmap

/**
 * Colour/shape detection on real 1280x720 frames. No OCR involved.
 *
 * Measured on captured game frames (calibration/daily_activities.json):
 *  - 「参加」button = gold plaque at (400|735, 175|275|375|475)
 *  - 「已完成」red stamp covers the same plaque
 *  - activity page = beige translucent panel + gold tab bar
 */
object VisualDetector {

    data class Join(
        val col: Int, val row: Int, val x: Int, val y: Int,
        val gold: Double, val red: Double,
        /** 参加 / 已完成 / 无 */
        val state: String
    )

    private const val SAMPLE_W = 80
    private const val SAMPLE_H = 36
    private const val STEP = 2

    private inline fun rgb(c: Int): Triple<Int, Int, Int> = Triple(
        (c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF
    )

    private fun isGold(r: Int, g: Int, b: Int) =
        r > 150 && g > 90 && r > g + 20 && g > b + 20 && r > b + 60

    private fun isRedStamp(r: Int, g: Int, b: Int) =
        r > 130 && r > g * 1.6 && r > b * 1.6

    private fun isBeige(r: Int, g: Int, b: Int) =
        r > 175 && g > 140 && b > 95 && r >= g && g >= b - 8

    private fun isGreen(r: Int, g: Int, b: Int) =
        g > 90 && g > r * 1.2 && g > b * 1.2

    /** Ratios of gold / red / green pixels in a small box centred at (cx,cy). */
    fun ratios(bitmap: Bitmap, cx: Int, cy: Int, w: Int = SAMPLE_W, h: Int = SAMPLE_H): Triple<Double, Double, Double> {
        val soft = try {
            if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        } catch (_: Exception) { bitmap }
        var gold = 0; var red = 0; var green = 0; var n = 0
        try {
            val x0 = (cx - w / 2).coerceAtLeast(0)
            val y0 = (cy - h / 2).coerceAtLeast(0)
            val x1 = (cx + w / 2).coerceAtMost(soft.width)
            val y1 = (cy + h / 2).coerceAtMost(soft.height)
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val (r, g, b) = rgb(soft.getPixel(x, y))
                    n++
                    if (isGold(r, g, b)) gold++
                    if (isRedStamp(r, g, b)) red++
                    if (isGreen(r, g, b)) green++
                    x += STEP
                }
                y += STEP
            }
        } finally { if (soft !== bitmap) soft.recycle() }
        if (n == 0) return Triple(0.0, 0.0, 0.0)
        return Triple(gold * 1.0 / n, red * 1.0 / n, green * 1.0 / n)
    }

    private fun beigeRatio(bitmap: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, step: Int): Double {
        val soft = try {
            if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        } catch (_: Exception) { bitmap }
        var hit = 0; var n = 0
        try {
            var y = y0
            while (y < y1) {
                var x = x0
                while (x < x1) {
                    val (r, g, b) = rgb(soft.getPixel(x, y))
                    n++; if (isBeige(r, g, b)) hit++
                    x += step
                }
                y += step
            }
        } finally { if (soft !== bitmap) soft.recycle() }
        return if (n == 0) 0.0 else hit * 1.0 / n
    }

    /** True when the beige activity panel + gold tab bar are on screen. */
    fun isActivityPage(bitmap: Bitmap): Boolean {
        val card = beigeRatio(bitmap, 150, 130, 780, 510, 12)
        val tab = beigeRatio(bitmap, 150, 78, 1100, 115, 8)
        // Team/accept/chapter panels share the same beige chrome; require real card buttons.
        return card > 0.22 && tab > 0.25 && joinGrid(bitmap).any { it.state != "无" }
    }

    /** 「日常活动」tab highlighted (bright gold) vs other dim tabs. */
    fun isDailyTab(bitmap: Bitmap): Boolean {
        val soft = try {
            if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        } catch (_: Exception) { bitmap }
        var hit = 0; var n = 0
        try {
            var y = 80; while (y < 112) {
                var x = 158; while (x < 292) {
                    val (r, g, b) = rgb(soft.getPixel(x, y))
                    n++; if (r > 185 && g > 140 && b < 175 && r > g + 12) hit++
                    x += 3
                }
                y += 3
            }
        } finally { if (soft !== bitmap) soft.recycle() }
        return n > 0 && hit * 1.0 / n > 0.30
    }

    /** State of all 8 calibrated join buttons on the current screen. */
    fun joinGrid(bitmap: Bitmap): List<Join> {
        val out = ArrayList<Join>()
        for (col in 0..1) for (row in 0..3) {
            val x = UiCalibration.JOIN_COL_X[col]
            val y = UiCalibration.JOIN_ROW_Y[row]
            val (gold, red, _) = ratios(bitmap, x, y)
            val state = when {
                red > 0.10 -> "已完成"
                gold > 0.22 -> "参加"
                else -> "无"
            }
            out.add(Join(col, row, x, y, gold, red, state))
        }
        return out
    }

    /**
     * Coarse classification of the screen reached after 「参加」.
     * Tomorrow's per-task walkthrough will extend this table (see StageJournal).
     */
    fun frameKind(bitmap: Bitmap): String {
        // Panels share the beige chrome, so test their UNIQUE widgets first.
        // 「自动组队设置」gold plaque at (1085,95) exists only on the team/match page.
        val teamGold = ratios(bitmap, 1085, 95).first
        if (teamGold > 0.35) return "组队匹配页"
        val acceptGold = ratios(bitmap, 1095, 165).first
        if (acceptGold > 0.20) return "接取面板"
        val goGold = ratios(bitmap, 1095, 648).first
        if (goGold > 0.20) return "章节关卡页"
        if (isActivityPage(bitmap)) return "活动页"
        return "野外/自动寻路"
    }
}
