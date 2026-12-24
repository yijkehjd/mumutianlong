package com.mumutianlong.assistant

import kotlin.math.abs

/**
 * Picks one safe tap target from the OCR lines. No hidden state, every decision is logged.
 *
 * Calibrated from two real screenshots:
 *  #1 「活动 / 日常活动」: 2-column x 4-row card grid on the left, read-only detail
 *     panel on the right, activity bar at the bottom.
 *  #2 「夺宝马贼」参加后: the game teleports into the OPEN WORLD (长白山 1线),
 *     walks itself (「取消跟随」), shows a quest tracker on the left, a chat box at
 *     the bottom, a skill column on the right, and often a center reward dialog
 *     whose close "X" has NO text -> must be tapped by calibrated coordinate.
 */
object Brain {
    data class Decision(
        val label: String,
        val x: Int,
        val y: Int,
        val reason: String,
        val completed: Boolean = false,
        /** True = the game is doing the work (auto-path / auto-combat); do nothing, no AI fallback. */
        val wait: Boolean = false
    )

    private fun join(lines: List<TextLine>): String {
        val sb = StringBuilder()
        for (l in lines) sb.append(l.text).append(" ")
        return sb.toString()
    }

    /** Text that is safe to consider as a tap target. HUD / chat / skills are excluded. */
    private fun usable(lines: List<TextLine>, width: Int, height: Int): List<TextLine> {
        val out = ArrayList<TextLine>()
        for (l in lines) {
            val fx = l.cx.toFloat() / width
            val fy = l.cy.toFloat() / height
            if (fy < 0.035f || fy > 0.97f) continue
            if (TaskFlows.containsAny(l.text, TaskFlows.FORBIDDEN_WORDS)) continue
            // Bottom chat box + dpad, right skill column, top icon row.
            if (fy > UiCalibration.CHAT_TOP && fx > UiCalibration.TRACK_RIGHT) continue
            if (fx > UiCalibration.SKILL_LEFT) continue
            if (fy < UiCalibration.TOP_ROW_BOTTOM && fx > UiCalibration.TOP_ROW_LEFT) continue
            out.add(l)
        }
        return out
    }

    /** A center reward dialog is only trusted when its unique wording sits in the dialog rect. */
    private fun hasDialog(lines: List<TextLine>, width: Int, height: Int): Boolean {
        for (l in lines) {
            if (!TaskFlows.containsAny(l.text, TaskFlows.DIALOG_WORDS)) continue
            val fx = l.cx.toFloat() / width
            val fy = l.cy.toFloat() / height
            if (fx > 0.55f && fx < 0.86f && fy > 0.30f && fy < 0.82f) return true
        }
        return false
    }

    private fun isField(raw: String): Boolean =
        TaskFlows.containsAny(raw, TaskFlows.AUTO_PATH_WORDS) ||
            TaskFlows.countAny(raw, TaskFlows.TRACK_WORDS) >= 2

    private fun isList(raw: String): Boolean {
        if (TaskFlows.containsAny(raw, TaskFlows.LIST_TAB_WORDS)) return true
        var hits = 0
        for (t in TaskFlows.ALL) if (TaskFlows.containsAny(raw, t.aliases)) hits++
        return hits >= 3
    }

    /** Human-readable scene name for the UI and the calibration log. */
    fun scene(lines: List<TextLine>, width: Int, height: Int): String {
        val raw = join(lines)
        return when {
            hasDialog(lines, width, height) -> "异常弹窗"
            TaskFlows.containsAny(raw, TaskFlows.POPUP_WORDS) -> "异常提示"
            TaskFlows.containsAny(raw, TaskFlows.COMPLETE_WORDS) -> "结算奖励"
            TaskFlows.containsAny(raw, TaskFlows.FAIL_WORDS) -> "失败/次数用尽"
            TaskFlows.containsAny(raw, TaskFlows.BATTLE_WORDS) -> "副本战斗"
            isField(raw) -> "野外寻路"
            isList(raw) -> "活动列表"
            else -> "未知界面"
        }
    }

    fun decide(
        lines: List<TextLine>, width: Int, height: Int, current: TaskFlows.Task?
    ): Decision? {
        val clean = usable(lines, width, height)
        val rawText = join(lines)
        val text = join(clean)

        fun find(words: List<String>, pool: List<TextLine> = clean): TextLine? {
            for (word in words) {
                for (l in pool) if (l.text.contains(word)) return l
            }
            return null
        }

        fun make(l: TextLine, reason: String, completed: Boolean = false): Decision = Decision(
            l.text,
            l.cx.coerceIn(8, width - 8),
            l.cy.coerceIn(8, height - 8),
            reason,
            completed
        )

        // 1. Center reward dialog: the "X" has no OCR text -> coordinate fallback.
        if (hasDialog(lines, width, height)) {
            val inDialog = clean.filter { UiCalibration.inDialog(it.cx, it.cy, width, height) }
            val close = find(TaskFlows.DIALOG_CLOSE_WORDS, inDialog)
            if (close != null) return make(close, "异常弹窗关闭（文字按钮）")
            val p = UiCalibration.dialogClose(width, height)
            return Decision(
                "[坐标]关闭弹窗",
                p.first.coerceIn(8, width - 8),
                p.second.coerceIn(8, height - 8),
                "弹窗关闭按钮无文字，按实测坐标关闭"
            )
        }

        // 2. Text-based abnormal popups.
        if (TaskFlows.containsAny(rawText, TaskFlows.POPUP_WORDS)) {
            val l = find(listOf("关闭", "确定", "取消", "重新连接", "返回"))
            if (l != null) return make(l, "异常弹窗关闭")
        }

        // 3. Settlement / completion evidence.
        if (TaskFlows.containsAny(text, TaskFlows.COMPLETE_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "通关结算", true)
            return Decision("结算等待", 0, 0, "识别到通关但无可点按钮", true, true)
        }

        // 4. Failure or exhausted attempts: close and move on.
        if (TaskFlows.containsAny(text, TaskFlows.FAIL_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "失败或次数用尽", true)
        }

        // 5. Battle: only enable the game's own auto combat, never cast skills ourselves.
        if (TaskFlows.containsAny(text, TaskFlows.BATTLE_WORDS)) {
            if (!text.contains("托管中") && !text.contains("自动战斗中")) {
                val l = find(TaskFlows.AUTO_WORDS)
                if (l != null) return make(l, "开启自动战斗")
            }
            return Decision("战斗等待", 0, 0, "游戏自动战斗中，交给游戏自己打", false, true)
        }

        // 6. Open world / auto path: absolutely no taps, no AI fallback.
        //    Quest tracker text like 「前往长白山…」 contains 前往 (an entry keyword),
        //    so this MUST come before any grid / generic matching.
        if (isField(rawText)) {
            return Decision("等待自动寻路", 0, 0, "游戏自动寻路/跟随中，交给游戏自己跑", false, true)
        }

        // Only the left card grid may contain tappable task buttons.
        val grid = ArrayList<TextLine>()
        for (l in clean) {
            if (l.cx >= width * UiCalibration.LIST_LEFT &&
                l.cx < width * UiCalibration.DETAIL_LEFT &&
                l.cy < height * UiCalibration.ACTIVE_BAR_TOP
            ) grid.add(l)
        }

        // 7. Prefer the button in the same card column/row as the current task title.
        if (current != null) {
            var title: TextLine? = null
            for (l in grid) {
                if (TaskFlows.containsAny(l.text, current.aliases)) { title = l; break }
            }
            val t = title
            if (t != null) {
                val col = UiCalibration.columnOf(t.cx, width)
                var best: TextLine? = null
                var bestDelta = Float.MAX_VALUE
                for (l in grid) {
                    if (!TaskFlows.containsAny(l.text, TaskFlows.ENTRY_WORDS)) continue
                    if (UiCalibration.columnOf(l.cx, width) != col) continue
                    val delta = abs(l.cy - t.cy).toFloat()
                    // Real row height is ~0.16*height; 0.11 keeps matches inside one row.
                    if (delta < height * 0.11f && delta < bestDelta && l.cx >= t.box.left) {
                        best = l; bestDelta = delta
                    }
                }
                if (best != null) return make(best, "当前任务同行按钮(${current.name}, 列$col)")
            }
        }

        // 8. Generic entry / confirm buttons. Entry is grid-only to avoid detail-panel text.
        val entry = find(TaskFlows.ENTRY_WORDS, grid)
        if (entry != null) return make(entry, "通用入口按钮（卡片区）")
        val confirm = find(TaskFlows.CONFIRM_WORDS)
        if (confirm != null) return make(confirm, "通用确认按钮")
        return null
    }
}
