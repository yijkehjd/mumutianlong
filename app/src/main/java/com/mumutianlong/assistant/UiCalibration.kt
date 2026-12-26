package com.mumutianlong.assistant

/**
 * Coordinates measured from 7 real game screenshots (2026-12-24), expressed as
 * fractions of the capture size so they survive resolution changes.
 * All source images were downscaled JPG/PNG (~830-860 wide); factor back to
 * 1280x720 is ~1.50 on x and ~1.52 on y. No true 1280x720 PNG was provided yet,
 * so template matching is not used - all taps are OCR boxes or proportional centers.
 */
object UiCalibration {

    // ── 活动页 / 卡片区 ────────────────────────────────────────────
    const val LIST_LEFT = 0.10f
    const val DETAIL_LEFT = 0.62f
    const val ACTIVE_BAR_TOP = 0.80f
    const val CARD_TOP = 0.18f
    const val TAB_CENTER_Y = 0.133f

    /** 日常活动 2-column split ~0.40w; 特别活动 ~0.364w. */
    fun columnSplit(tab: String): Float = if (tab == "特别活动") 0.364f else 0.40f

    /** Card row centers for the 日常活动 4-row grid (y/height). */
    val ROW_CENTERS: List<Float> = listOf(0.267f, 0.428f, 0.581f, 0.715f)

    /** 「参加」button centers (x/width, y/height), 2-column x 4-row grid. */
    val JOIN_BUTTONS: List<Pair<Float, Float>> = listOf(
        0.309f to 0.306f, 0.583f to 0.306f,
        0.309f to 0.467f, 0.583f to 0.467f,
        0.309f to 0.606f, 0.583f to 0.606f,
        0.309f to 0.740f, 0.583f to 0.740f
    )
    /** 「参加」in 特别活动 first row (measured on 天阙争锋). */
    val JOIN_SPECIAL_FIRST: Pair<Float, Float> = 0.311f to 0.281f

    /** 日常活动 8 cards, row-major, exactly matching JOIN_BUTTONS order. */
    private val DAILY_ORDER: List<String> = listOf(
        "每日任务", "帮会任务", "英雄试炼", "夺宝马贼",
        "江湖历练", "武林悬赏令", "科举考试", "分金定穴"
    )

    /** Coordinate-only join button for a task, used when OCR cannot read the screen. */
    fun joinFor(name: String, tab: String, width: Int, height: Int): Pair<Int, Int>? {
        if (tab == "特别活动") {
            return (JOIN_SPECIAL_FIRST.first * width).toInt() to
                (JOIN_SPECIAL_FIRST.second * height).toInt()
        }
        val i = DAILY_ORDER.indexOf(name)
        if (i < 0 || i >= JOIN_BUTTONS.size) return null
        val p = JOIN_BUTTONS[i]
        return (p.first * width).toInt() to (p.second * height).toInt()
    }

    /** Tab centers (x/width) on the 活动 page, measured on 特别活动 screenshots. */
    fun tabX(tab: String): Float? = when (tab) {
        "日常活动" -> 0.164f
        "限时活动" -> 0.282f
        "特别活动" -> 0.393f
        "天外活动" -> 0.505f
        "休闲闲趣" -> 0.622f
        "即将开启" -> 0.733f
        "客服专区" -> 0.857f
        else -> null
    }

    fun tabCenter(tab: String, width: Int, height: Int): Pair<Int, Int>? {
        val x = tabX(tab) ?: return null
        return (x * width).toInt() to (TAB_CENTER_Y * height).toInt()
    }

    // ── 关闭按钮（三种界面，位置各不相同）────────────────────────────
    /** Reward/item dialog: 18880绑定元宝 / 使用（3）. */
    val CLOSE_REWARD: Pair<Float, Float> = 0.770f to 0.400f
    /** NPC dialog: 田宇 / 领取每日任务. */
    val CLOSE_NPC: Pair<Float, Float> = 0.821f to 0.374f
    /** Activity page / team page top-right X. */
    val CLOSE_PAGE: Pair<Float, Float> = 0.945f to 0.080f

    fun closeFor(scene: String, width: Int, height: Int): Pair<Int, Int>? {
        val p = when (scene) {
            "奖励弹窗" -> CLOSE_REWARD
            "NPC对话" -> CLOSE_NPC
            "活动列表", "组队界面" -> CLOSE_PAGE
            else -> return null
        }
        return (p.first * width).toInt() to (p.second * height).toInt()
    }

    /** Top 「活动」icon: returns from the field / NPC to the activity page. */
    val RETURN_ACTIVITY: Pair<Float, Float> = 0.731f to 0.128f
    /** 「领取每日任务」green button in the NPC dialog. */
    val ACCEPT_DAILY: Pair<Float, Float> = 0.464f to 0.536f

    fun returnActivity(width: Int, height: Int): Pair<Int, Int> =
        (RETURN_ACTIVITY.first * width).toInt() to (RETURN_ACTIVITY.second * height).toInt()

    fun acceptDaily(width: Int, height: Int): Pair<Int, Int> =
        (ACCEPT_DAILY.first * width).toInt() to (ACCEPT_DAILY.second * height).toInt()

    // ── 野外主界面区域屏蔽 ──────────────────────────────────────────
    const val CHAT_TOP = 0.78f
    const val TRACK_RIGHT = 0.28f
    const val SKILL_LEFT = 0.775f
    const val TOP_ROW_BOTTOM = 0.16f
    const val TOP_ROW_LEFT = 0.55f

    /** Center reward dialog rect (851x470 source). */
    const val DIALOG_LEFT = 0.609f
    const val DIALOG_RIGHT = 0.781f
    const val DIALOG_TOP = 0.374f
    const val DIALOG_BOTTOM = 0.783f

    fun columnOf(cx: Int, width: Int, tab: String): Int = when {
        cx < width * LIST_LEFT -> -1
        cx < width * columnSplit(tab) -> 0
        cx < width * DETAIL_LEFT -> 1
        else -> -1
    }

    fun inDialog(cx: Int, cy: Int, width: Int, height: Int): Boolean {
        val fx = cx.toFloat() / width
        val fy = cy.toFloat() / height
        return fx >= DIALOG_LEFT && fx <= DIALOG_RIGHT && fy >= DIALOG_TOP && fy <= DIALOG_BOTTOM
    }

    // ── v6.0 实机校准（1280×720 原始 PNG，2026-12-24）─────────────────
    // 来源：MuMu 实机采集，日常活动页 6 帧（含长按慢拖滚动），见 calibration/daily_activities.json
    // 这是唯一可信的坐标来源，旧版比例外推坐标已废弃。
    const val OPEN_ACTIVITY_X = 925
    const val OPEN_ACTIVITY_Y = 70
    const val DAILY_TAB_X = 225
    const val DAILY_TAB_Y = 95
    const val PAGE_CLOSE_X = 1215
    const val PAGE_CLOSE_Y = 95

    /** 两列卡片左上角图标框起点（75×75）；行距 112px，实机金色像素带实测。 */
    val ICON_COL_X: List<Int> = listOf(155, 480)
    val ICON_ROW_Y: List<Int> = listOf(125, 237, 349, 461)

    /** 「参加」/「已完成」红章中心：左列 400，右列 730；按钮中心 = 图标顶边 +75。 */
    val JOIN_COL_X: List<Int> = listOf(400, 730)
    val JOIN_ROW_Y: List<Int> = listOf(200, 312, 425, 537)

    /** 必须长按慢拖；快速 swipe 无效，起点必须在两列卡片间隙的空白处。 */
    const val SCROLL_X = 465
    const val SCROLL_FROM_Y = 480
    const val SCROLL_TO_Y = 170
    /** 实测 400~2500ms 均可滚动；取 1000ms 兼顾「长按慢拖」语义与速度（原 2500ms）。 */
    const val SCROLL_DURATION_MS = 1000
    /** 实测 4 次滚动到底；完成的卡片会重排，v7.0 允许更多滚动并反向回退。 */
    const val MAX_SCROLLS = 4

    // ── v7.0 实机控件坐标（_day2 全流程采集）──────────────────────────
    /** 商店 4 行「购买」按钮 y；x = 735(左列) / 1110(右列)。 */
    val SHOP_ROW_Y: List<Int> = listOf(196, 326, 423, 542)
    const val PROMPT_OK_X = 770
    const val PROMPT_OK_Y = 472
    const val NPC_GREEN_X = 596
    const val NPC_GREEN_Y = 390
    const val BUY_CONFIRM_X = 640
    const val BUY_CONFIRM_Y = 462
    const val SUBMIT_X = 640
    const val SUBMIT_Y = 551
    const val COMPLETE_X = 974
    const val COMPLETE_Y = 510
    const val ZHIZUN_X = 1067
    const val ZHIZUN_Y = 610
    const val CHALLENGE_X = 973
    const val CHALLENGE_Y = 614
    const val LOTTERY_X = 640
    const val LOTTERY_Y = 345
    const val GIFT_USE_X = 890
    const val GIFT_USE_Y = 510

    /** 参加后已观测到的界面按钮。 */
    val ACCEPT_BUTTONS: List<Pair<Int, Int>> = listOf(1095 to 165, 1095 to 245, 1095 to 325, 1095 to 405, 1095 to 485)
    val TEAM_MATCH_CANCEL: Pair<Int, Int> = 640 to 155
    val CHAPTER_GO: Pair<Int, Int> = 1095 to 648

    fun joinCenter(col: Int, row: Int): Pair<Int, Int> =
        JOIN_COL_X[col.coerceIn(0, 1)] to JOIN_ROW_Y[row.coerceIn(0, 3)]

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
