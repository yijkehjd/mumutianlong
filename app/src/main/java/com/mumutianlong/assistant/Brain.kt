package com.mumutianlong.assistant

import kotlin.math.abs

/** Picks one safe tap target from the OCR lines. No hidden state, every decision is logged. */
object Brain {
    data class Decision(
        val label: String,
        val x: Int,
        val y: Int,
        val reason: String,
        val completed: Boolean
    )

    fun decide(lines: List<TextLine>, width: Int, height: Int, current: TaskFlows.Task?): Decision? {
        val safe = ArrayList<TextLine>()
        for (l in lines) {
            if (l.cy.toFloat() < height * 0.04f) continue
            if (l.cy.toFloat() > height * 0.97f) continue
            if (TaskFlows.containsAny(l.text, TaskFlows.FORBIDDEN_WORDS)) continue
            safe.add(l)
        }
        val all = StringBuilder()
        for (l in safe) all.append(l.text).append(" ")
        val text = all.toString()

        fun find(words: List<String>): TextLine? {
            for (word in words) {
                for (l in safe) if (l.text.contains(word)) return l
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

        // 1. Unexpected dialogs must be dismissed first.
        if (TaskFlows.containsAny(text, TaskFlows.POPUP_WORDS)) {
            val l = find(listOf("关闭", "确定", "取消", "重新连接", "返回"))
            if (l != null) return make(l, "异常弹窗关闭")
        }

        // 2. Settlement / completion evidence.
        if (TaskFlows.containsAny(text, TaskFlows.COMPLETE_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "通关结算", true)
            return Decision("结算等待", 0, 0, "识别到通关但无可点按钮", true)
        }

        // 3. Failure or exhausted attempts: close and move on.
        if (TaskFlows.containsAny(text, TaskFlows.FAIL_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "失败或次数用尽", true)
        }

        // 4. Battle: only enable the game's own auto combat, never cast skills ourselves.
        if (TaskFlows.containsAny(text, listOf("自动战斗", "托管中", "BOSS", "血量"))) {
            if (!text.contains("托管中") && !text.contains("自动战斗中")) {
                val l = find(TaskFlows.AUTO_WORDS)
                if (l != null) return make(l, "开启自动战斗")
            }
            return null
        }

        // 5. Prefer the button on the same row as the current task title.
        if (current != null) {
            var title: TextLine? = null
            for (l in safe) {
                if (TaskFlows.containsAny(l.text, current.aliases)) { title = l; break }
            }
            val t = title
            if (t != null) {
                var best: TextLine? = null
                var bestDelta = Float.MAX_VALUE
                for (l in safe) {
                    if (!TaskFlows.containsAny(l.text, TaskFlows.ENTRY_WORDS)) continue
                    val delta = abs(l.cy - t.cy).toFloat()
                    if (delta < height * 0.14f && delta < bestDelta && l.cx >= t.box.left) {
                        best = l; bestDelta = delta
                    }
                }
                if (best != null) return make(best, "当前任务同行按钮(${current.name})")
            }
        }

        // 6. Generic entry / confirm buttons.
        val entry = find(TaskFlows.ENTRY_WORDS)
        if (entry != null) return make(entry, "通用入口按钮")
        val confirm = find(TaskFlows.CONFIRM_WORDS)
        if (confirm != null) return make(confirm, "通用确认按钮")
        return null
    }
}
