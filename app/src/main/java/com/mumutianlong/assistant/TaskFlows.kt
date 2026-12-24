package com.mumutianlong.assistant

/** Business data only: the task queue, keyword lists and timing. No state machine here. */
object TaskFlows {
    const val CYCLE_MS = 2000L
    const val CLICK_INTERVAL_MS = 1400L
    const val AI_MIN_INTERVAL_MS = 4500L
    const val STALL_LIMIT = 10
    const val RETURN_AFTER_STALL = 8
    const val PREF_TASKS = "enabled_tasks"

    /** tab = the 「活动」page tab where this entry actually appears.
     *  fieldTimeoutMs > 0 marks a field/auto-path task: after tapping 参加 the game
     *  teleports into the open world and walks itself; the engine waits, dismisses
     *  dialogs, then returns to the activity page to start the next round. */
    data class Task(
        val name: String,
        val group: String,
        val aliases: List<String>,
        val limit: Int,
        val tab: String = "日常活动",
        val unlimited: Boolean = false,
        val fieldTimeoutMs: Long = 0L
    )

    /**
     * Calibrated against real screenshots (2026-12-24):
     * 「日常活动」shows exactly 8 cards. Dungeon entries with tab != 日常活动
     * are kept but will not be searched until the matching tab screenshot arrives.
     * Order inside a group is the execution order; groups stay contiguous for the UI.
     */
    val ALL: List<Task> = listOf(
        // ── 每日任务 ──────────────────────────────────────────────
        Task("每日任务", "每日任务", listOf("每日任务", "日常任务"), 10),
        Task("帮会任务", "每日任务", listOf("帮会任务"), 1),
        Task("江湖历练", "每日任务", listOf("江湖历练"), 1, unlimited = true),
        Task("武林悬赏令", "每日任务", listOf("武林悬赏令", "悬赏令"), 5),
        Task("科举考试", "每日任务", listOf("科举考试", "科举"), 1),
        // ── 夺宝马贼（实测：参加后传送长白山野外，自动寻路）─────────
        Task("夺宝马贼", "夺宝马贼",
            listOf("夺宝马贼(多倍)", "夺宝马贼（多倍）", "夺宝马贼", "马贼"), 15,
            fieldTimeoutMs = 90000L),
        // ── 每日副本（本页可见）───────────────────────────────────
        Task("英雄试炼", "每日副本", listOf("英雄试炼"), 3, unlimited = true),
        Task("分金定穴", "每日副本", listOf("分金定穴"), 1),
        // ── 每日副本（疑在别的标签页，待截图确认）───────────────────
        Task("珍珑棋局", "每日副本", listOf("珍珑棋局"), 2, "限时活动"),
        Task("燕子坞", "每日副本", listOf("燕子坞"), 2, "限时活动"),
        Task("四绝庄", "每日副本", listOf("四绝庄"), 2, "限时活动"),
        Task("老三环", "每日副本", listOf("老三环"), 3, "限时活动"),
        Task("缥缈峰", "每日副本", listOf("缥缈峰"), 2, "限时活动"),
        Task("英雄四绝庄", "每日副本", listOf("英雄四绝庄"), 2, "限时活动")
    )

    // Ordered by priority: the first matching keyword wins.
    val ENTRY_WORDS = listOf("一键完成", "一键领取", "扫荡", "参加", "前往", "挑战", "进入副本", "进入", "接取", "匹配")
    val CONFIRM_WORDS = listOf("领取奖励", "领取", "确定", "确认", "继续", "关闭", "返回活动", "退出副本", "离开")
    val AUTO_WORDS = listOf("自动战斗", "托管", "自动")
    val COMPLETE_WORDS = listOf("副本完成", "通关成功", "挑战成功", "恭喜通关", "副本结算", "通关", "胜利")
    val FAIL_WORDS = listOf("挑战失败", "副本失败", "战斗失败", "次数不足", "次数已用完", "今日次数已满", "活跃度已满", "无法参加")
    val POPUP_WORDS = listOf("系统公告", "更新提示", "网络异常", "重新连接", "验证码", "安全验证", "实名认证", "防沉迷", "背包已满", "组队失败", "队友离线")

    /** Center reward/item dialog seen right after 夺宝马贼 参加: 「18880绑定元宝」+「使用（3）」. */
    val DIALOG_WORDS = listOf("绑定元宝", "使用（", "使用(", "18880绑定")
    val DIALOG_CLOSE_WORDS = listOf("关闭", "确定", "取消", "返回", "跳过")

    /** Game is walking itself; the tool must NOT tap anything (except closing dialogs). */
    val AUTO_PATH_WORDS = listOf("取消跟随", "跟随中", "自动寻路", "寻路中", "自动战斗中", "托管中")
    /** Quest-tracker / field anchors from the real screenshot. */
    val TRACK_WORDS = listOf("组队(", "打探女真族", "找到长白山", "前往长白山", "女真族", "多倍", "童立", "取消跟随")
    val BATTLE_WORDS = listOf("自动战斗", "托管中", "BOSS", "血量")

    /** Tab labels of the 「活动」page; used later for tab switching, currently protected from taps. */
    val LIST_TAB_WORDS = listOf("日常活动", "限时活动", "特别活动", "天外活动", "休闲闲趣", "即将开启", "客服专区")

    /** Real status strings seen on the list page and in the field. */
    val COUNT_WORDS = listOf("次数", "活跃", "今日活跃值", "每日0点刷新", "组队(", "跟随", "多倍")

    /** Never tap these. Covers the right detail panel, bottom activity bar,
     *  HUD icons, chat channel and skill column. */
    val FORBIDDEN_WORDS = listOf(
        "充值", "购买", "礼包", "元宝", "删除", "退出登录", "切换账号", "客服", "分享", "设置",
        "攻略", "推送", "周常", "客服专区",
        "活动说明", "等级需求", "参与形式", "活动时间", "活动奖励", "活动列表",
        "今日活跃值", "每日0点刷新", "即将开启",
        "日常活动", "限时活动", "特别活动", "天外活动", "休闲闲趣",
        "背包", "显示设置", "排行榜", "商城", "福利", "累冲", "变身", "使用",
        "绑定元宝", "长白山", "1线", "和平", "系统", "帮会频道", "世界频道"
    )

    fun containsAny(text: String, words: List<String>): Boolean {
        for (w in words) if (text.contains(w)) return true
        return false
    }

    fun countAny(text: String, words: List<String>): Int {
        var n = 0
        for (w in words) if (text.contains(w)) n++
        return n
    }
}
