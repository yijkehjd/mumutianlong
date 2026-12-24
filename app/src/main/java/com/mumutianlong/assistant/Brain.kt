package com.mumutianlong.assistant

import kotlin.math.abs

/**
 * Scene recognition + phased state machine, calibrated from 7 real screenshots.
 *
 * Screens seen so far: 活动/日常活动 list, 活动/特别活动 list (with 红色「已完成」
 * stamps and 金色「参加」), NPC 田宇 dialog, 组队 page, 长白山/苏州 open world,
 * and a center reward dialog. Each of the three page/dialog types has its own
 * close-X coordinate - they are NOT interchangeable.
 *
 * v5.1: scene voting also uses NAME-LEVEL clues from the APK resource map
 * (ResourceClues.kt). The 9 primary Scenes values are unchanged, so closeFor()
 * coordinates still apply. A log-only detail label is exposed via detailScene().
 */
object Brain {
    data class Decision(
        val label: String,
        val x: Int,
        val y: Int,
        val reason: String,
        val completed: Boolean = false,
        /** True = the game is doing the work; no tap, no AI fallback. */
        val wait: Boolean = false,
        val nextPhase: Phase? = null,
        /** Finished before we started (red 已完成 stamp): jump to the next task. */
        val skip: Boolean = false,
        val scene: String = Scenes.UNKNOWN
    )

    private fun join(lines: List<TextLine>): String {
        val sb = StringBuilder()
        for (l in lines) sb.append(l.text).append(" ")
        return sb.toString()
    }

    private fun usable(lines: List<TextLine>, width: Int, height: Int): List<TextLine> {
        val out = ArrayList<TextLine>()
        for (l in lines) {
            val fx = l.cx.toFloat() / width
            val fy = l.cy.toFloat() / height
            if (fy < 0.035f || fy > 0.97f) continue
            if (TaskFlows.containsAny(l.text, TaskFlows.FORBIDDEN_WORDS)) continue
            if (fy > UiCalibration.CHAT_TOP && fx > UiCalibration.TRACK_RIGHT) continue
            if (fx > UiCalibration.SKILL_LEFT) continue
            if (fy < UiCalibration.TOP_ROW_BOTTOM && fx > UiCalibration.TOP_ROW_LEFT) continue
            out.add(l)
        }
        return out
    }

    private fun cardArea(clean: List<TextLine>, width: Int, height: Int): List<TextLine> {
        val out = ArrayList<TextLine>()
        for (l in clean) {
            if (l.cx >= width * UiCalibration.LIST_LEFT &&
                l.cx < width * UiCalibration.DETAIL_LEFT &&
                l.cy >= height * UiCalibration.CARD_TOP &&
                l.cy < height * UiCalibration.ACTIVE_BAR_TOP
            ) out.add(l)
        }
        return out
    }

    /** A center reward dialog is only trusted when its unique wording sits in the dialog rect. */
    private fun hasRewardDialog(lines: List<TextLine>, width: Int, height: Int): Boolean {
        for (l in lines) {
            if (!TaskFlows.containsAny(l.text, TaskFlows.DIALOG_WORDS)) continue
            val fx = l.cx.toFloat() / width
            val fy = l.cy.toFloat() / height
            if (fx > 0.55f && fx < 0.86f && fy > 0.30f && fy < 0.82f) return true
        }
        return false
    }

    /** Name-level clues from the APK add a second, independent vote to each scene. */
    fun scene(lines: List<TextLine>, width: Int, height: Int): String {
        val raw = join(lines)
        val teamHits = TaskFlows.countAny(raw, TaskFlows.TEAM_WORDS)
        val teamStrong = ResourceClues.containsAny(raw, ResourceClues.TEAM_STRONG)
        val pageHits = TaskFlows.countAny(raw, TaskFlows.PAGE_WORDS)
        val cluePageHits = ResourceClues.countAny(raw, ResourceClues.ACTIVITY)
        return when {
            hasRewardDialog(lines, width, height) -> Scenes.REWARD
            TaskFlows.containsAny(raw, TaskFlows.NPC_WORDS) ||
                ResourceClues.containsAny(raw, ResourceClues.ACCEPT) -> Scenes.NPC
            teamHits >= 2 || teamStrong -> Scenes.TEAM
            pageHits >= 2 || cluePageHits >= 2 ||
                TaskFlows.containsAny(raw, TaskFlows.LIST_TAB_WORDS) -> Scenes.LIST
            TaskFlows.containsAny(raw, TaskFlows.POPUP_WORDS) -> Scenes.POPUP
            TaskFlows.containsAny(raw, TaskFlows.COMPLETE_WORDS) -> Scenes.SETTLEMENT
            TaskFlows.containsAny(raw, TaskFlows.BATTLE_WORDS) -> Scenes.BATTLE
            TaskFlows.containsAny(raw, TaskFlows.AUTO_PATH_WORDS) ||
                TaskFlows.countAny(raw, TaskFlows.TRACK_WORDS) >= 2 ||
                ResourceClues.countAny(raw, ResourceClues.FIELD) >= 2 -> Scenes.FIELD
            else -> Scenes.UNKNOWN
        }
    }

    /** Finer-grained, log-only label derived from APK module-name clues. */
    fun detailScene(lines: List<TextLine>): String? = ResourceClues.detail(join(lines))

    fun decide(
        lines: List<TextLine>, width: Int, height: Int,
        current: TaskFlows.Task?, phase: Phase
    ): Decision? {
        val clean = usable(lines, width, height)
        val cards = cardArea(clean, width, height)
        val rawText = join(lines)
        val text = join(clean)
        val sc = scene(lines, width, height)
        val tab = current?.tab ?: "日常活动"

        fun find(words: List<String>, pool: List<TextLine> = clean): TextLine? {
            for (word in words) {
                for (l in pool) if (l.text.contains(word)) return l
            }
            return null
        }

        fun make(l: TextLine, reason: String, completed: Boolean = false, next: Phase? = null): Decision =
            Decision(l.text, l.cx.coerceIn(8, width - 8), l.cy.coerceIn(8, height - 8),
                reason, completed, false, next, false, sc)

        fun coord(p: Pair<Int, Int>, label: String, reason: String,
                  next: Phase? = null, completed: Boolean = false): Decision =
            Decision(label, p.first.coerceIn(8, width - 8), p.second.coerceIn(8, height - 8),
                reason, completed, false, next, false, sc)

        fun wait(reason: String, next: Phase? = null): Decision =
            Decision("等待", 0, 0, reason, false, true, next, false, sc)

        fun go(next: Phase, reason: String): Decision =
            Decision("阶段跳转", 0, 0, reason, false, true, next, false, sc)

        // ── Global overrides (apply in every phase) ──────────────────
        if (sc == Scenes.REWARD) {
            val inDialog = clean.filter { UiCalibration.inDialog(it.cx, it.cy, width, height) }
            val close = find(TaskFlows.DIALOG_CLOSE_WORDS, inDialog)
            if (close != null) return make(close, "奖励弹窗关闭（文字按钮）")
            val p = UiCalibration.closeFor(Scenes.REWARD, width, height)
            if (p != null) return coord(p, "[坐标]关闭弹窗", "奖励弹窗 X 无文字，按弹窗专用坐标关闭")
        }
        if (sc == Scenes.POPUP) {
            val l = find(listOf("关闭", "确定", "取消", "重新连接", "返回"))
            if (l != null) return make(l, "异常提示关闭")
            val p = UiCalibration.closeFor(sc, width, height)
            if (p != null) return coord(p, "[坐标]关闭提示", "异常提示按场景坐标关闭")
        }
        if (sc == Scenes.SETTLEMENT || TaskFlows.containsAny(text, TaskFlows.COMPLETE_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "通关结算领奖", true, Phase.RETURN)
            return Decision("结算等待", 0, 0, "识别到通关但无可点按钮", true, true,
                Phase.RETURN, false, sc)
        }
        if (TaskFlows.containsAny(text, TaskFlows.FAIL_WORDS)) {
            val l = find(TaskFlows.CONFIRM_WORDS)
            if (l != null) return make(l, "失败或次数用尽", true, Phase.RETURN)
        }
        if (sc == Scenes.BATTLE) {
            if (!text.contains("托管中") && !text.contains("自动战斗中")) {
                val l = find(TaskFlows.AUTO_WORDS)
                if (l != null) return make(l, "开启自动战斗", false, Phase.BATTLE)
            }
            return wait("游戏自动战斗中，交给游戏自己打", Phase.BATTLE)
        }

        // ── Phase dispatch ──────────────────────────────────────────
        val task = current
        if (task == null) return wait("任务队列已跑完")

        return when (phase) {
            Phase.LIST -> {
                if (sc != Scenes.LIST) {
                    coord(UiCalibration.returnActivity(width, height), "[坐标]返回活动",
                        "不在活动页，点顶部「活动」返回", Phase.LIST)
                } else {
                    val onRightTab = cards.any { l ->
                        TaskFlows.ALL.any { t -> t.tab == tab && TaskFlows.containsAny(l.text, t.aliases) }
                    }
                    if (onRightTab) go(Phase.CARD, "已在 ${tab} 页，开始定位卡片")
                    else {
                        val p = UiCalibration.tabCenter(tab, width, height)
                        if (p != null) coord(p, "[坐标]切标签", "切换到「$tab」标签页", Phase.CARD)
                        else go(Phase.CARD, "无标签坐标，直接尝试定位卡片")
                    }
                }
            }

            Phase.CARD -> {
                if (sc != Scenes.LIST) {
                    coord(UiCalibration.returnActivity(width, height), "[坐标]返回活动",
                        "卡片阶段却不在活动页，返回", Phase.LIST)
                } else {
                    var title: TextLine? = null
                    for (l in cards) {
                        if (TaskFlows.containsAny(l.text, task.aliases)) { title = l; break }
                    }
                    val t = title
                    if (t == null) {
                        val p = UiCalibration.tabCenter(tab, width, height)
                        if (p != null) coord(p, "[坐标]切标签", "卡片区未见「${task.name}」，切回「$tab」", Phase.CARD)
                        else go(Phase.LIST, "找不到任务卡片，回到列表阶段")
                    } else {
                        val col = UiCalibration.columnOf(t.cx, width, tab)
                        val near = cards.filter {
                            UiCalibration.columnOf(it.cx, width, tab) == col &&
                                abs(it.cy - t.cy).toFloat() < height * 0.11f
                        }
                        val stamped = near.any { TaskFlows.containsAny(it.text, TaskFlows.DONE_WORDS) }
                        if (stamped) {
                            Decision("[跳过]${task.name}", 0, 0,
                                "卡片盖「已完成」红章，跳过本项", false, true,
                                Phase.RETURN, true, sc)
                        } else {
                            var best: TextLine? = null
                            var bestDelta = Float.MAX_VALUE
                            for (l in near) {
                                if (!TaskFlows.containsAny(l.text, TaskFlows.ENTRY_WORDS)) continue
                                val d = abs(l.cy - t.cy).toFloat()
                                if (d < bestDelta && l.cx >= t.box.left) { best = l; bestDelta = d }
                            }
                            val b = best
                            if (b != null) {
                                val next = when {
                                    task.dialogAccept -> Phase.ACCEPT
                                    task.fieldTimeoutMs > 0 -> Phase.FIELD
                                    else -> Phase.BATTLE
                                }
                                make(b, "当前任务同行参加(${task.name}, 列$col)", false, next)
                            } else {
                                val p = UiCalibration.nearestJoin(t.cx, t.cy, width, height)
                                if (p != null) coord(p, "[坐标]参加", "OCR 未读到参加按钮，按卡片网格兜底",
                                    if (task.dialogAccept) Phase.ACCEPT else Phase.FIELD)
                                else wait("卡片无参加按钮（可能已完成或需滚动）", Phase.RETURN)
                            }
                        }
                    }
                }
            }

            Phase.ACCEPT -> {
                when (sc) {
                    Scenes.NPC -> {
                        val l = find(TaskFlows.ACCEPT_WORDS)
                        if (l != null) make(l, "接取每日任务", false, Phase.FIELD)
                        else coord(UiCalibration.acceptDaily(width, height), "[坐标]领取每日任务",
                            "NPC 对话按钮按坐标兜底", Phase.FIELD)
                    }
                    Scenes.FIELD -> go(Phase.FIELD, "已接取任务，进入野外自动")
                    Scenes.LIST -> go(Phase.CARD, "接取阶段回到列表，重新定位卡片")
                    else -> wait("等待 NPC 对话或自动寻路出现", Phase.FIELD)
                }
            }

            Phase.FIELD -> {
                when (sc) {
                    Scenes.BATTLE -> go(Phase.BATTLE, "野外进入战斗")
                    Scenes.LIST -> go(Phase.CARD, "自动寻路结束回到活动页")
                    Scenes.NPC -> go(Phase.ACCEPT, "野外出现 NPC 对话")
                    else -> wait("游戏自动寻路/跟随中，交给游戏自己跑")
                }
            }

            Phase.BATTLE -> {
                when (sc) {
                    Scenes.BATTLE -> wait("游戏自动战斗中，交给游戏自己打")
                    Scenes.SETTLEMENT -> go(Phase.SETTLEMENT, "战斗结束进入结算")
                    Scenes.LIST -> go(Phase.CARD, "战斗后回到活动页")
                    else -> go(Phase.FIELD, "战斗画面消失，回到野外等待")
                }
            }

            Phase.SETTLEMENT -> {
                // Usually handled by the global settlement override above.
                if (sc == Scenes.LIST) go(Phase.CARD, "结算完成已在活动页")
                else wait("等待结算领奖按钮出现")
            }

            Phase.RETURN -> {
                if (sc == Scenes.LIST) go(Phase.CARD, "已在活动页，继续下一项")
                else coord(UiCalibration.returnActivity(width, height), "[坐标]返回活动",
                    "点顶部「活动」返回列表", Phase.LIST)
            }
        }
    }
}
