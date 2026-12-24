package com.mumutianlong.assistant

/**
 * Coordinate-driven fallback for screens where OCR reads nothing.
 *
 * The game UI is fixed at 1280x720 and the 8 「日常活动」cards plus their 「参加」
 * buttons were measured from real screenshots. When the Chinese OCR keeps
 * returning zero lines (outlined / gradient game fonts), the engine still has to
 * operate: it replays a deterministic tap sequence instead of stalling forever.
 *
 * OCR is always preferred. As soon as a frame with text appears, RunnerService
 * calls reset() and Brain takes over again.
 */
class ScriptFallback {

    data class Step(
        val label: String,
        val x: Int,
        val y: Int,
        val reason: String,
        /** Minimum time before the next step is allowed. */
        val holdMs: Long,
        /** True when one full attempt of the current task has finished. */
        val finished: Boolean = false
    )

    private var stepIndex = 0
    private var nextAt = 0L
    private var taskName = ""
    var round = 0
        private set

    fun reset() {
        stepIndex = 0
        nextAt = 0L
        taskName = ""
        round = 0
    }

    private fun build(task: TaskFlows.Task, w: Int, h: Int): List<Step> {
        val back = UiCalibration.returnActivity(w, h)
        val tab = UiCalibration.tabCenter(task.tab, w, h)
            ?: (0.164f * w).toInt() to (UiCalibration.TAB_CENTER_Y * h).toInt()
        val join = UiCalibration.joinFor(task.name, task.tab, w, h)
            ?: UiCalibration.nearestJoin((0.31f * w).toInt(), (0.31f * h).toInt(), w, h)
        val confirm = if (task.dialogAccept) {
            UiCalibration.acceptDaily(w, h)
        } else {
            UiCalibration.closeFor(Scenes.REWARD, w, h) ?: back
        }
        return listOf(
            Step("[脚本]返回活动", back.first, back.second, "OCR 无文字：先点顶部「活动」", 1400L),
            Step("[脚本]切标签", tab.first, tab.second, "切到「${task.tab}」", 1200L),
            Step(
                "[脚本]参加", join?.first ?: back.first, join?.second ?: back.second,
                "按实测网格点「${task.name}」的参加", 2400L
            ),
            Step(
                "[脚本]确认/关闭", confirm.first, confirm.second,
                if (task.dialogAccept) "NPC 对话领取每日任务" else "关闭奖励弹窗/确认", 2000L
            ),
            Step("[脚本]交给游戏", 0, 0, "等待游戏自动寻路与战斗，不点击", 45000L),
            Step("[脚本]一轮结束", back.first, back.second, "回到活动页准备下一轮", 1400L, true)
        )
    }

    /** Returns the step to execute now, or null while waiting for the hold timer. */
    fun next(task: TaskFlows.Task, w: Int, h: Int, now: Long): Step? {
        if (task.name != taskName) {
            taskName = task.name
            stepIndex = 0
            nextAt = now
            round = 0
        }
        if (now < nextAt) return null
        val steps = build(task, w, h)
        val s = steps[stepIndex % steps.size]
        stepIndex++
        nextAt = now + s.holdMs
        if (s.finished) {
            round++
            stepIndex = 0
        }
        return s
    }
}
