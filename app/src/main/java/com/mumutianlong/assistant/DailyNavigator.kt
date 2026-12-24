package com.mumutianlong.assistant

import android.graphics.Bitmap
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * ============================================================================
 *  FIXED FLOW - EVERY FUTURE VERSION MUST KEEP THIS ORDER
 * ============================================================================
 *  1. tap the top 「活动」 icon            -> open activity page
 *  2. tap 「日常活动」 tab                 -> ONLY this tab is in scope
 *  3. look for the target activity card
 *  4. if it is NOT on the current screen: LONG-PRESS + SLOW DRAG upward
 *     (465,480 -> 465,170, 2500ms; a fast swipe is ignored by the game)
 *  5. repeat 3-4 until found (max 4 scrolls = bottom of the list)
 *  6. tap that card's 「参加」 button
 *  7. handle the screen that follows, let the game auto-complete, return
 *
 *  This replaces the old OCR-driven / blind coordinate-replay approach.
 *  OCR still exists for diagnostics, but is NOT on the main loop any more.
 * ============================================================================
 */
class DailyNavigator(private val matcher: IconMatcher) {

    data class Action(
        val kind: String,                 // tap | scroll | wait | skip | back
        val x: Int = 0, val y: Int = 0,
        val reason: String = "",
        val finishTask: Boolean = false
    )

    private enum class S { OPEN, TAB, FIND, JOINED, WAIT, BACK }

    private var state = S.OPEN
    private var scrolls = 0
    private var taskName = ""
    private var waitUntil = 0L
    private var unclear = 0

    fun reset() {
        state = S.OPEN
        scrolls = 0
        taskName = ""
        waitUntil = 0L
        unclear = 0
    }

    val stateLabel: String get() = state.name

    /** Returns the next action of the fixed flow, or null when nothing to do. */
    fun next(b: Bitmap, task: TaskFlows.Task, now: Long): Action? {
        if (task.name != taskName) {
            taskName = task.name
            state = S.OPEN
            scrolls = 0
            waitUntil = 0L
            unclear = 0
            StageJournal.record(task.name, "开始", "启用固定流程：活动→日常活动→查找→滚动→参加")
        }
        return when (state) {
            S.OPEN -> {
                if (!VisualDetector.isActivityPage(b)) {
                    Action("tap", UiCalibration.OPEN_ACTIVITY_X, UiCalibration.OPEN_ACTIVITY_Y,
                        "① 点顶部「活动」进入活动页")
                } else {
                    state = S.TAB
                    next(b, task, now)
                }
            }
            S.TAB -> {
                if (!VisualDetector.isDailyTab(b)) {
                    Action("tap", UiCalibration.DAILY_TAB_X, UiCalibration.DAILY_TAB_Y,
                        "② 切到「日常活动」标签")
                } else {
                    state = S.FIND
                    StageJournal.record(task.name, "日常活动", "已进入日常活动页，开始查找卡片")
                    next(b, task, now)
                }
            }
            S.FIND -> find(b, task, now)
            S.JOINED -> afterJoin(b, task, now)
            S.WAIT -> {
                if (now < waitUntil) {
                    Action("wait", reason = "⑦ 游戏自动寻路/战斗中，工具不点击")
                } else {
                    state = S.BACK
                    Action("tap", UiCalibration.OPEN_ACTIVITY_X, UiCalibration.OPEN_ACTIVITY_Y,
                        "一轮结束，点「活动」回列表")
                }
            }
            S.BACK -> Action("back", reason = "一轮完成", finishTask = true)
        }
    }

    private fun find(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        val hits = matcher.find(b)
        val hero = TaskFlows.isHeroName(task.name)
        val hit = hits.firstOrNull { h ->
            if (hero) h.icon.startsWith("hero_") || TaskFlows.isHeroName(h.name)
            else h.name == task.name || task.aliases.any { it == h.name }
        }
        if (hit == null) {
            return if (scrolls < UiCalibration.MAX_SCROLLS) {
                scrolls++
                StageJournal.record(task.name, "滚动", "第 $scrolls 次长按慢拖上拉")
                Action("scroll", UiCalibration.SCROLL_X, UiCalibration.SCROLL_FROM_Y,
                    "③④ 当前屏没有「${task.name}」，长按空白处慢拖上拉（第 $scrolls 次）")
            } else {
                state = S.BACK
                Action("skip", reason = "滚到列表底部仍未找到「${task.name}」，跳过", finishTask = true)
            }
        }
        // Icon row -> calibrated join-button row.
        var row = 0
        var bestD = Int.MAX_VALUE
        for (i in UiCalibration.ICON_ROW_Y.indices) {
            val d = abs(hit.y - UiCalibration.ICON_ROW_Y[i])
            if (d < bestD) { bestD = d; row = i }
        }
        val (jx, jy) = UiCalibration.joinCenter(hit.col, row)
        val (gold, red, _) = VisualDetector.ratios(b, jx, jy)
        StageJournal.record(task.name, "找到卡片",
            "图标 ${hit.icon}(${hit.name}) col=${hit.col} y=${hit.y} 分数=${"%.2f".format(hit.score)} 按钮($jx,$jy) 金${"%.2f".format(gold)} 红${"%.2f".format(red)}")
        return when {
            red > 0.10 -> {
                state = S.BACK
                Action("skip", reason = "「${task.name}」已盖「已完成」红章，跳过", finishTask = true)
            }
            gold > 0.18 -> {
                unclear = 0
                state = S.JOINED
                Action("tap", jx, jy, "⑥ 点「${task.name}」的参加 ($jx,$jy)")
            }
            else -> {
                unclear++
                if (unclear >= 3) {
                    unclear = 0
                    state = S.JOINED
                    Action("tap", jx, jy, "⑥ 按钮状态不明但图标已命中且坐标可信，点参加 ($jx,$jy)")
                } else {
                    Action("wait", reason = "卡片可见但按钮状态不明（金${"%.2f".format(gold)} 红${"%.2f".format(red)}），等下一帧")
                }
            }
        }
    }

    /**
     * Post-「参加」 handling. Today all target tasks are already finished, so only
     * the three screen shapes actually observed are wired up. Tomorrow's per-task
     * walkthrough extends this table via StageJournal evidence.
     */
    private fun afterJoin(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        val kind = VisualDetector.frameKind(b)
        StageJournal.record(task.name, "参加后界面", kind)
        return when (kind) {
            "活动页" -> Action("wait", reason = "参加后仍在活动页，等待界面切换")
            "接取面板" -> {
                val p = UiCalibration.ACCEPT_BUTTONS.firstOrNull {
                    VisualDetector.ratios(b, it.first, it.second).first > 0.20
                }
                if (p != null) Action("tap", p.first, p.second, "接取面板：点「接取」(${p.first},${p.second})")
                else Action("wait", reason = "接取面板未识别到可用接取按钮")
            }
            "组队匹配页" -> Action("wait", reason = "组队/匹配中，等待游戏自动进入")
            "章节关卡页" -> Action("tap", UiCalibration.CHAPTER_GO.first, UiCalibration.CHAPTER_GO.second,
                "章节页：点「前往」")
            else -> {
                state = S.WAIT
                waitUntil = now + 45000L
                Action("wait", reason = "已进入野外/自动寻路，交给游戏自动完成")
            }
        }
    }
}

/** One-line-per-stage evidence log; tomorrow's per-task walkthrough reads this. */
object StageJournal {
    @Volatile private var file: File? = null

    fun attach(dir: File) { file = File(dir, "stage_journal.txt") }

    fun record(task: String, stage: String, detail: String) {
        val f = file ?: return
        try {
            FileWriter(f, true).use { w ->
                w.write("[${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}] $task | $stage | $detail\n")
            }
        } catch (_: Exception) {}
        Engine.log("[环节] $task · $stage · $detail")
    }
}
