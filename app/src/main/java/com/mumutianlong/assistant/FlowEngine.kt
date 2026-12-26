package com.mumutianlong.assistant

import android.graphics.Bitmap

/**
 * ============================================================================
 *  v7.0 FLOW ENGINE - EVERY FUTURE VERSION MUST KEEP THE FIXED ENTRY FLOW
 * ============================================================================
 *  ① 点顶部「活动」(925,70)
 *  ② 点「日常活动」标签 (225,95)，其余标签永不参与
 *  ③ 图标模板在当前屏找目标卡片
 *  ④ 当前屏没有 -> 长按空白处慢拖上拉 (465,480->465,170)，
 *     实测 400~2500ms 均有效，v7.2 取 1000ms 提速；快速 swipe 仍无效，
 *     且不再做反向回退（到底即判定跳过，省掉 3 次无效慢拖）
 *  ⑤ 金色「参加」按钮靠颜色比例动态定位行中心（滚动中间态行位会偏移）
 *  ⑥ 之后按任务类型走各自的流程分支，游戏自动寻路/战斗，工具只在
 *     控件出现的那一帧点击，不盲等固定时长
 *
 *  Recognition = real-frame widget templates (WidgetBank) + colour ratios,
 *  NOT OCR (the game's art TTF gives 0 OCR lines and costs ~45s/frame).
 * ============================================================================
 */
class FlowEngine {

    data class Action(
        val kind: String,              // tap | scroll | wait | skip | done
        val x: Int = 0, val y: Int = 0,
        val reason: String = "",
        val finishTask: Boolean = false,
        val scrollUp: Boolean = true,
        val fast: Boolean = false      // ask the loop for the shortest re-check
    )

    private enum class Mode { NAV, RUN }

    private var mode = Mode.NAV
    private var curTask = ""
    private var scrolls = 0
    private var navStep = 0
    /** 固定流程②已无条件执行过，避免 daily_tab 模板误命中导致跳过该步。 */
    private var tabFixed = false
    /** 连续滚动后画面签名不变的次数，用于提前判定列表到底。 */
    private var bottomStreak = 0
    private var lastScrollSig = 0L
    private var curSig = 0L
    private var needPanel = false
    private var joinAt = 0L
    private var phaseAt = 0L
    private var inDungeon = false
    private var dungeonAt = 0L
    private var enteredField = false
    private var xuanshangRounds = 0
    private var lotterySeen = false
    private var lastSig = 0L
    private var stableSince = 0L
    /** v7.4: 触发传送/场景切换的点击之后，禁止注入点击的冷却截止时刻（ms）。 */
    private var sceneGuardUntil = 0L

    val stateLabel: String get() = when (mode) {
        Mode.NAV -> "固定流程" + (if (needPanel) "/重开面板" else "") + "(step$navStep,滚动$scrolls)"
        Mode.RUN -> "执行中" + (if (inDungeon) "/副本内" else "") + (if (enteredField) "/场景活动" else "")
    }

    fun reset() {
        mode = Mode.NAV
        curTask = ""
        scrolls = 0
        navStep = 0
        tabFixed = false
        bottomStreak = 0
        lastScrollSig = 0L
        needPanel = false
        joinAt = 0L; phaseAt = 0L
        inDungeon = false; enteredField = false
        dungeonAt = 0L
        xuanshangRounds = 0
        lotterySeen = false
        lastSig = 0L; stableSince = 0L
        sceneGuardUntil = 0L
    }

    private fun tap(x: Int, y: Int, why: String, finish: Boolean = false, fast: Boolean = true) =
        Action("tap", x, y, why, finish, fast = fast)

    private fun finish(why: String) = Action("done", reason = why, finishTask = true, fast = true)

    private fun wait(why: String, fast: Boolean = false) = Action("wait", reason = why, fast = fast)

    /** Main entry: one decision per captured frame. */
    fun next(b: Bitmap, task: TaskFlows.Task, now: Long, sig: Long): Action? {
        if (task.name != curTask) {
            reset(); curTask = task.name
            StageJournal.record(task.name, "开始", "v7.0 固定流程：活动→日常活动→查找→慢拖→参加（${task.kind}）")
        }
        curSig = sig
        if (sig == lastSig) { if (stableSince == 0L) stableSince = now } else { stableSince = 0L; lastSig = sig }
        return when (mode) {
            Mode.NAV -> nav(b, task, now)
            Mode.RUN -> run(b, task, now)
        }
    }

    // ─────────────────────────── 固定流程 ①~⑤ ───────────────────────────
    private fun nav(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        // v7.4: 刚点过 BOSS 绿钮/揭榜后处于场景切换，暂停重开面板的点击
        if (now < sceneGuardUntil) return wait("场景切换/传送加载中，暂停点击 ${sceneGuardUntil - now}ms")
        // v7.5: 改用活动页专属模板判定；v7.4 的蓝色比例 >0.22 会在游戏主界面误判为活动页，
        // 导致启动段 ②→①→①→② 来回点击。daily_tab 在特别活动页也会命中，但步骤②会无条件切日常活动。
        val onPage = WidgetBank.hit("daily_tab", b) || WidgetBank.hit("close_panel", b)

        // v7.3: 剧情/NPC 对话框遮挡固定流程时先关 X。实测 v7.2 被主线「前往长白山」
        // 对话挡住后连点 ①(925,70) 5 次、白等 13 秒；关掉遮挡后立即恢复固定流程。
        if (WidgetBank.hit("close_npc", b) && !WidgetBank.hit("close_panel", b)) {
            return tap(1062, 267, "遮挡处理：先关 NPC 对话框 X (1062,267)")
        }

        // Re-opening the 武林悬赏令 panel after a boss fight: fixed entry, then 参加.
        if (needPanel) {
            if (WidgetBank.hit("close_panel", b) &&
                (WidgetBank.hit("zhizun", b) || WidgetBank.hit("claim", b))) {
                needPanel = false; navStep = 0
                StageJournal.record(task.name, "重开面板", "已回到武林悬赏令面板")
                return run(b, task, now)
            }
            return when (navStep) {
                0 -> {
                    // v7.5: 已在活动页时跳过①，避免点活动把已打开的面板关掉
                    if (onPage) {
                        navStep = 2
                        tap(UiCalibration.DAILY_TAB_X, UiCalibration.DAILY_TAB_Y, "重开面板② 点日常活动")
                    } else {
                        navStep = 1
                        tap(UiCalibration.OPEN_ACTIVITY_X, UiCalibration.OPEN_ACTIVITY_Y, "重开面板① 点活动")
                    }
                }
                1 -> { navStep = 2; tap(UiCalibration.DAILY_TAB_X, UiCalibration.DAILY_TAB_Y, "重开面板② 点日常活动") }
                2 -> {
                    // v7.5: 点③后重置 phaseAt，给面板打开留足 6 秒；
                    // v7.4 未重置，phaseAt 停在点 BOSS 绿钮时刻，点③后立刻判超时重走①，每轮多 6 次无效点击。
                    navStep = 3; phaseAt = now
                    tap(400, 423, "重开面板③ 点武林悬赏令参加")
                }
                else -> {
                    // 6 秒后面板仍未出现才重走固定入口
                    if (now - phaseAt > 6000L) {
                        phaseAt = now; navStep = 1
                        return tap(UiCalibration.OPEN_ACTIVITY_X, UiCalibration.OPEN_ACTIVITY_Y,
                            "过场结束后重试固定入口① 点活动")
                    }
                    wait("等待面板出现（${task.name}）")
                }
            }
        }

        if (!onPage) {
            tabFixed = false
            return tap(UiCalibration.OPEN_ACTIVITY_X, UiCalibration.OPEN_ACTIVITY_Y, "① 点顶部「活动」进入活动页")
        }
        // ② 无条件执行一次：daily_tab 模板在「特别活动」页也命中 1.00，
        // v7.1 因此停在错误标签页滚 10 次找不到英雄副本。
        if (!tabFixed) {
            tabFixed = true
            return tap(UiCalibration.DAILY_TAB_X, UiCalibration.DAILY_TAB_Y, "② 切到「日常活动」标签（固定流程，无条件执行）")
        }

        val rows = WidgetBank.joinRows(b)
        val hero = TaskFlows.isHeroName(task.name)
        var targetRow: WidgetBank.JoinRow? = null
        var targetName = ""
        for (r in rows) {
            val (name, score) = WidgetBank.cardName(b, r.col, r.y)
            if (score < WidgetBank.TH_ICON) continue
            val ok = if (hero) name == "英雄副本" || TaskFlows.isHeroName(name)
                     else name == task.name || task.aliases.any { it == name }
            if (ok) { targetRow = r; targetName = name; break }
        }
        // 滚动后画面签名没变 = 已经到底，再滚也是浪费；v7.2 提前跳过。
        if (lastScrollSig != 0L && curSig == lastScrollSig) bottomStreak++ else bottomStreak = 0
        val hitRow = targetRow ?: return if (scrolls < TaskFlows.MAX_SCROLL_STEPS &&
            bottomStreak < TaskFlows.SCROLL_BOTTOM_STEPS) {
            scrolls++
            lastScrollSig = curSig
            val r = "③④ 当前屏没有「${task.name}」，长按慢拖上拉（第 $scrolls 次，${UiCalibration.SCROLL_DURATION_MS}ms）"
            StageJournal.record(task.name, "滚动", r)
            // 不再反向慢拖回退：v7.1 后 3 次纯属浪费（约 18s）
            Action("scroll", UiCalibration.SCROLL_X, UiCalibration.SCROLL_FROM_Y, r,
                scrollUp = true, fast = true)
        } else {
            StageJournal.record(task.name, "跳过", "列表内未找到「${task.name}」（可能今日已完成或未开放/已到底）")
            finish("「${task.name}」今日已完成/未开放或列表到底，跳过")
        }

        if (hitRow.done) {
            StageJournal.record(task.name, "已完成", "卡片盖红章，自动跳过")
            return finish("「${task.name}」已盖「已完成」红章，自动跳过（无需勾选取消）")
        }
        if (!hitRow.joinable) return wait("按钮状态不明，等下一帧", fast = true)
        val jx = UiCalibration.JOIN_COL_X[hitRow.col]
        StageJournal.record(task.name, "参加", "识别卡片「$targetName」col=${hitRow.col} → 按钮($jx,${hitRow.y}) 金${"%.2f".format(hitRow.gold)}")
        mode = Mode.RUN
        joinAt = now; phaseAt = now
        return tap(jx, hitRow.y, "⑤ 点「${task.name}」的参加 ($jx,${hitRow.y})")
    }

    // ─────────────────────── 参加后：按类型分支 ─────────────────────────
    private fun run(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        return when (task.kind) {
            TaskFlows.K_DAILY -> dailyRings(b, task, now)
            TaskFlows.K_XUANSHANG -> xuanshang(b, task, now)
            else -> common(b, task, now)
        }
    }

    /** 老三环/四绝庄/燕子坞/缥缈峰/英雄本/决战少室山/夺宝马贼/反贼入侵 */
    private fun common(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        val elapsed = now - joinAt
        // 超时保护必须最优先：v7.1 的 popup 分支提前 return，弹窗长期遮挡时连超时都走不到。
        if (elapsed > TaskFlows.MAX_TASK_MS) return finish("超时保护，结束「${task.name}」")
        val greens = WidgetBank.score("green_npc", b)
        val closeNpc = WidgetBank.score("close_npc", b)
        val popup = WidgetBank.score("gift_use", b) >= WidgetBank.TH ||
            WidgetBank.score("close_reward", b) >= WidgetBank.TH
        val prompt = (WidgetBank.score("go", b) >= WidgetBank.TH && WidgetBank.score("match", b) >= WidgetBank.TH) ||
            (WidgetBank.score("confirm", b) >= WidgetBank.TH && WidgetBank.score("cancel", b) >= WidgetBank.TH)

        // 首领挑战面板（决战少室山）必须先点「挑战」才真正进副本
        if (task.kind == TaskFlows.K_DIRECT && WidgetBank.score("challenge", b) >= WidgetBank.TH) {
            inDungeon = true; dungeonAt = now; phaseAt = now
            StageJournal.record(task.name, "挑战", "首领挑战面板 → 点挑战 (973,614)")
            return tap(973, 614, "点「挑战」进入少室山副本")
        }

        // 提示框：右侧永远是确认键（立刻前往 / 确定）
        if (prompt) {
            phaseAt = now
            StageJournal.record(task.name, "提示框", "点右侧确认 (770,472)")
            return tap(770, 472, "⑥ 提示框点「立刻前往/确定」(770,472)")
        }

        // NPC 对话页绿色按钮：副本/活动入口
        if (greens >= WidgetBank.TH_GREEN || (closeNpc >= WidgetBank.TH && WidgetBank.score("complete", b) < WidgetBank.TH)) {
            // 场景活动结束信号：点过进入按钮后再次回到 NPC 对话页
            if (task.kind == TaskFlows.K_FIELD && enteredField && now - phaseAt > 45000L) {
                StageJournal.record(task.name, "完成", "场景活动结束，回到 NPC 对话页")
                return finish("场景活动结束（回到 NPC 对话页）")
            }
            inDungeon = true; dungeonAt = now; phaseAt = now
            if (task.kind == TaskFlows.K_FIELD) enteredField = true
            // 英雄本 NPC 页绿色按钮在 (596,450)「缥缈峰英雄本」，
            // v7.1 固定点 (596,390) 会点到「挑战：缥缈峰」而进错本。
            val npcY = if (TaskFlows.isHeroName(task.name)) 450 else 390
            StageJournal.record(task.name, "NPC对话", "点绿色按钮 (596,$npcY) 绿${"%.2f".format(greens)}")
            return tap(596, npcY, "⑦ 点 NPC 绿色进入按钮 (596,$npcY)")
        }

        // 通关判定：v7.1 把副本内任意奖励弹窗 + 40s 就当通关（39s 就切下一个副本）。
        // v7.2 改为「进副本 ≥90s 且画面签名稳定 ≥4s」，不再依赖弹窗。
        if (inDungeon && now - dungeonAt > TaskFlows.DUNGEON_CLEAR_MIN_MS &&
            stableSince > 0L && now - stableSince > 4000L) {
            StageJournal.record(task.name, "通关", "副本内≥90s 且画面稳定≥4s，判定完成")
            return finish("副本结算后画面稳定，判定通关")
        }

        // 奖励/道具弹窗：铁律「不要让工具自动点击物品使用」——绝不注入任何点击。
        // 也不盲点 X（v7.1 城市画面/过场误命中时盲点 9 次），只等待宿主看屏处理。
        if (popup) {
            phaseAt = now
            return wait("出现奖励/道具弹窗，按规则不点使用，等待宿主处理")
        }

        // 场景内自动活动：画面长期静止即认为结束
        if (task.kind == TaskFlows.K_FIELD && enteredField && stableSince > 0L &&
            now - stableSince > TaskFlows.FIELD_STILL_MS && now - phaseAt > 60000L) {
            return finish("场景活动画面静止，判定结束")
        }
        if (elapsed > TaskFlows.MAX_TASK_MS) return finish("超时保护，结束「${task.name}」")
        return wait("等待游戏自动寻路/战斗（${task.name}）")
    }

    /** 每日任务 10 环：只在控件出现的那一帧点击 */
    private fun dailyRings(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        if (WidgetBank.score("lottery", b) >= WidgetBank.TH) {
            lotterySeen = true
            StageJournal.record(task.name, "抽奖", "10/10 环完成，点点击抽奖")
            return tap(640, 345, "10 环转盘：点「点击抽奖」")
        }
        if (lotterySeen && WidgetBank.score("gift_use", b) >= WidgetBank.TH) {
            StageJournal.record(task.name, "完成", "每日任务礼包出现，全部结束（不点使用）")
            return finish("每日任务礼包出现，判定完成（不点使用）")
        }
        if (WidgetBank.score("buy_ok", b) >= WidgetBank.TH) return tap(640, 462, "购买确认框：点「确定」")
        if (WidgetBank.score("submit", b) >= WidgetBank.TH) return tap(640, 551, "提交道具框：点「提交」")
        if (WidgetBank.score("complete", b) >= WidgetBank.TH) return tap(974, 510, "拜访环：点「完成任务」领奖")
        // v7.3: NPC 对话框绿钮兜底。v7.2 实测「领取每日任务/旷世之宝/连通经脉」三个绿钮
        // 全部没点（宿主帧 green_npc=0.78~0.82 却静默 2~3.5 分钟），而对话框右上角 X
        // (close_npc) 稳定 ≥0.99；common() 早有同款兜底，这里补齐，自己点 (596,390)。
        val need = WidgetBank.needTag(b)
        // 商店「需要」角标优先购买；只有不是商店面板时才用对话框兜底点绿钮。
        if (need == null && WidgetBank.hit("close_npc", b)) {
            return tap(596, 390, "NPC 对话框：点绿色任务按钮 (596,390)")
        }
        if (need != null) {
            val x = if (need.first == 0) 735 else 1110
            val y = UiCalibration.SHOP_ROW_Y[need.second]
            StageJournal.record(task.name, "商店", "需要角标 col=${need.first} row=${need.second} → 购买($x,$y)")
            return tap(x, y, "商店：点高亮「需要」行的购买 ($x,$y)")
        }
        if (WidgetBank.score("green_npc", b) >= WidgetBank.TH_GREEN) return tap(596, 390, "绿色任务按钮 (596,390)")
        if (now - joinAt > TaskFlows.MAX_TASK_MS) return finish("每日任务超时保护，结束")
        return wait("每日任务：等待自动寻路/采集/战斗")
    }

    /** 武林悬赏令：只接至尊，结束领奖，循环下一轮 */
    private fun xuanshang(b: Bitmap, task: TaskFlows.Task, now: Long): Action {
        if (needPanel) return nav(b, task, now)
        val claim = WidgetBank.score("claim", b)
        val zhizun = WidgetBank.score("zhizun", b)
        val costConfirm = WidgetBank.score("confirm", b) >= WidgetBank.TH &&
            WidgetBank.score("cancel", b) >= WidgetBank.TH
        val green = WidgetBank.score("green_npc", b)
        val popup = WidgetBank.score("gift_use", b) >= WidgetBank.TH ||
            WidgetBank.score("close_reward", b) >= WidgetBank.TH

        when {
            // v7.3 修复：确认框必须排第一。v7.2 把 zhizun 放在 costConfirm 前，
            // 确认框弹出时背景面板的「100揭榜」仍命中（实测 confirm/cancel/zhizun 全 1.00），
            // 于是无限点揭榜 24 次、卡死 1 分钟，costConfirm 永远轮不到。
            costConfirm -> {
                phaseAt = now
                // v7.4/v7.5: 点「确定」后游戏立即读条传送，3.5s 内不注入任何点击，
                // 避免 zhizun 在加载帧上再次命中点 (1067,610) 打断传送（XS73-1）。
                sceneGuardUntil = now + 3500L
                return tap(770, 472, "确认「是否花费100揭取至尊悬赏令」")
            }
            // v7.4: 场景切换冷却窗口（确认框本身不受限，须优先点确定）。
            now < sceneGuardUntil -> return wait("武林悬赏令：场景切换/传送加载中，暂停点击 ${sceneGuardUntil - now}ms")
            claim >= WidgetBank.TH -> {
                xuanshangRounds++
                phaseAt = now
                sceneGuardUntil = now + 1500L
                StageJournal.record(task.name, "领奖", "第 $xuanshangRounds 轮领取奖赏 (1067,610)")
                if (xuanshangRounds >= 5) return tap(1067, 610, "最后一轮「领取奖赏」", finish = true)
                return tap(1067, 610, "至尊卡点「领取奖赏」")
            }
            zhizun >= WidgetBank.TH -> {
                phaseAt = now
                sceneGuardUntil = now + 2500L
                StageJournal.record(task.name, "揭榜", "点至尊「100 揭榜」(1067,610)")
                return tap(1067, 610, "接至尊悬赏令「100 揭榜」")
            }
            // v7.3: BOSS 绿钮同样补 close_npc 兜底（宿主帧 green_npc=0.821 时引擎未点，
            // 由巡检代点后绕过 needPanel 状态机，工具不会重开面板领奖）。
            green >= WidgetBank.TH_GREEN ||
                (WidgetBank.hit("close_npc", b) && claim < WidgetBank.TH &&
                    zhizun < WidgetBank.TH && !costConfirm) -> {
                phaseAt = now
                // v7.5: 点绿钮后进入进图/战斗过场，6s 内不点任何顶部/左侧入口（XS74-1）
                sceneGuardUntil = now + 6000L
                needPanel = true; navStep = 0
                StageJournal.record(task.name, "BOSS对话", "点绿色「[至尊悬赏令]」后需重开面板领奖")
                return tap(596, 390, "BOSS 对话页点绿色按钮")
            }
            popup -> return wait("武林悬赏令：出现奖励弹窗，不点使用")
        }
        if (now - joinAt > TaskFlows.MAX_TASK_MS) return finish("武林悬赏令超时保护，结束")
        return wait("武林悬赏令：等待自动寻路/战斗/过场")
    }
}
