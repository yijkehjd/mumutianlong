package com.mumutianlong.assistant

/**
 * Coordinates measured from real game screenshots, expressed as fractions of
 * the actual capture size so they survive resolution changes.
 *
 * Source #1: 「活动 / 日常活动」列表 (831x469 JPG, uniformly scaled from
 * 1280x720 by ~0.65; converted back with factor 1.538).
 * Source #2: 「夺宝马贼(多倍)」点参加后的野外主界面 (851x470 JPG,
 * converted back with 1.504 on x / 1.532 on y).
 */
object UiCalibration {

    // ── 活动列表页 ────────────────────────────────────────────────
    /** Left card area starts around x=130/1280. */
    const val LIST_LEFT = 0.10f
    /** Right detail panel begins around x=815/1280; buttons in it must never be tapped. */
    const val DETAIL_LEFT = 0.62f
    /** Boundary between the two task-card columns, around x=512/1280. */
    const val COLUMN_SPLIT = 0.40f
    /** Bottom activity bar starts around y=577/720. */
    const val ACTIVE_BAR_TOP = 0.80f
    /** Tab row center around y=105/720. */
    const val TAB_CENTER_Y = 0.145f

    /** Card row centers (y/height): ~192, 308, 418, 515 on a 720-high capture. */
    val ROW_CENTERS: List<Float> = listOf(0.267f, 0.428f, 0.581f, 0.715f)

    /** 「参加」button centers (x/width, y/height) for the 2-column x 4-row grid. */
    val JOIN_BUTTONS: List<Pair<Float, Float>> = listOf(
        0.309f to 0.306f, 0.583f to 0.306f,
        0.309f to 0.467f, 0.583f to 0.467f,
        0.309f to 0.606f, 0.583f to 0.606f,
        0.309f to 0.740f, 0.583f to 0.740f
    )

    // ── 野外主界面（马贼参加后）────────────────────────────────────
    /** Bottom chat / dpad area starts around y=367/470. */
    const val CHAT_TOP = 0.78f
    /** Left quest-tracker column ends around x=238/851. */
    const val TRACK_RIGHT = 0.28f
    /** Right skill / bag column starts around x=660/851. */
    const val SKILL_LEFT = 0.775f
    /** Top icon row (活动/商城/排行榜/小地图) ends around y=75/470. */
    const val TOP_ROW_BOTTOM = 0.16f
    const val TOP_ROW_LEFT = 0.55f

    /** Center reward dialog measured at x 518..665 / y 176..368 (851x470). */
    const val DIALOG_LEFT = 0.609f
    const val DIALOG_RIGHT = 0.781f
    const val DIALOG_TOP = 0.374f
    const val DIALOG_BOTTOM = 0.783f
    /** The circular "X" has no OCR text; tap it by coordinate. */
    val DIALOG_CLOSE: Pair<Float, Float> = 0.770f to 0.400f
    /** Top 「活动」icon: returns from the field to the activity page. */
    val RETURN_ACTIVITY: Pair<Float, Float> = 0.731f to 0.128f

    fun columnOf(cx: Int, width: Int): Int = when {
        cx < width * LIST_LEFT -> -1
        cx < width * COLUMN_SPLIT -> 0
        cx < width * DETAIL_LEFT -> 1
        else -> -1
    }

    /** Nearest calibrated 「参加」center for a target, or null when outside the grid. */
    fun nearestJoin(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int>? {
        if (x > width * DETAIL_LEFT || y > height * ACTIVE_BAR_TOP) return null
        var best: Pair<Float, Float>? = null
        var bestD = Float.MAX_VALUE
        for (p in JOIN_BUTTONS) {
            val dx = p.first - x.toFloat() / width
            val dy = p.second - y.toFloat() / height
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = p }
        }
        val p = best ?: return null
        return (p.first * width).toInt() to (p.second * height).toInt()
    }

    fun dialogClose(width: Int, height: Int): Pair<Int, Int> =
        (DIALOG_CLOSE.first * width).toInt() to (DIALOG_CLOSE.second * height).toInt()

    fun returnActivity(width: Int, height: Int): Pair<Int, Int> =
        (RETURN_ACTIVITY.first * width).toInt() to (RETURN_ACTIVITY.second * height).toInt()

    fun inDialog(cx: Int, cy: Int, width: Int, height: Int): Boolean {
        val fx = cx.toFloat() / width
        val fy = cy.toFloat() / height
        return fx >= DIALOG_LEFT && fx <= DIALOG_RIGHT && fy >= DIALOG_TOP && fy <= DIALOG_BOTTOM
    }
}
