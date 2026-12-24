package com.mumutianlong.assistant

/**
 * Coordinates measured from real game screenshots, expressed as fractions of
 * the actual capture size so they survive resolution changes.
 *
 * Source #1: 「活动 / 日常活动」列表 (831x469 JPG, uniformly scaled from
 * 1280x720 by ~0.65; converted back with factor 1.538).
 */
object UiCalibration {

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
}
