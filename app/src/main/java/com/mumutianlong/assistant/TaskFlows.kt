package com.mumutianlong.assistant

/**
 * Business data only, rebuilt from 7 real screenshots (2026-12-24).
 * Real dungeon entries live on the 「特别活动」tab, NOT 「限时活动」.
 */
object TaskFlows {
    const val CYCLE_MS = 2000L
    const val CLICK_INTERVAL_MS = 1400L
    const val AI_MIN_INTERVAL_MS = 4500L
    const val STALL_LIMIT = 10
    const val RETURN_AFTER_STALL = 8
    const val PHASE_TIMEOUT_MS = 120000L
    /** The same target may be tapped again after this long (recovery taps must retry). */
    const val SAME_TARGET_RETRY_MS = 6000L
    /** Consecutive zero-line OCR frames before coordinate fallback takes over. */
    const val SCRIPT_ZERO_OCR_FRAMES = 2
    const val PREF_TASKS = "enabled_tasks"
    const val PREF_SCRIPT = "script_fallback"

    data class Task(
        val name: String,
        val group: String,
        val aliases: List<String>,
        val limit: Int,
        val tab: String = "日常活动",
        val unlimited: Boolean = false,
        /** >0 = open-world auto-path task: wait a round, then return via top 「活动」. */
        val fieldTimeoutMs: Long = 0L,
        /** 参加 leads to an NPC dialog that must be accepted with 「领取每日任务」. */
        val dialogAccept: Boolean = false
    )

    /** 日常活动 8 cards (screenshot #1) + 特别活动 10 cards (screenshots #6/#7). */
    val ALL: List<Task> = listOf(
        // ── 每日任务（日常活动页）──────────────────────────────────
        Task("每日任务", "每日任务", listOf("每日任务", "日常任务"), 10, dialogAccept = true),
        Task("帮会任务", "每日任务", listOf("帮会任务"), 1),
        Task("江湖历练", "每日任务", listOf("江湖历练"), 1, unlimited = true),
        Task("武林悬赏令", "每日任务", listOf("武林悬赏令", "悬赏令"), 5),
        Task("科举考试", "每日任务", listOf("科举考试", "科举"), 1),
        // ── 夺宝马贼 ────────────────────────────────────────────
        Task("夺宝马贼", "夺宝马贼",
            listOf("夺宝马贼(多倍)", "夺宝马贼（多倍）", "夺宝马贼", "马贼"), 15,
            fieldTimeoutMs = 90000L),
        // ── 每日副本（日常活动页可见 2 项）──────────────────────────
        Task("英雄试炼", "每日副本", listOf("英雄试炼"), 3, unlimited = true),
        Task("分金定穴", "每日副本", listOf("分金定穴"), 1),
        // ── 每日副本（特别活动页，实测 10 项）───────────────────────
        Task("天阙争锋", "每日副本", listOf("天阙争锋"), 1, "特别活动"),
        Task("决战少室山", "每日副本", listOf("决战少室山"), 1, "特别活动"),
        Task("膜拜城主", "每日副本", listOf("膜拜城主"), 1, "特别活动"),
        Task("反贼入侵", "每日副本", listOf("反贼入侵"), 1, "特别活动"),
        Task("天命四绝庄", "每日副本", listOf("天命四绝庄"), 1, "特别活动"),
        Task("燕子坞", "每日副本", listOf("燕子坞"), 1, "特别活动"),
        Task("四绝庄", "每日副本", listOf("四绝庄"), 1, "特别活动"),
        Task("老三环", "每日副本", listOf("老三环"), 1, "特别活动"),
        Task("缥缈峰", "每日副本", listOf("缥缈峰"), 1, "特别活动"),
        Task("英雄缥缈峰", "每日副本", listOf("英雄缥缈峰"), 1, "特别活动")
    )

    // Ordered by priority: the first matching keyword wins.
    // v5.1: broadened with NAME-LEVEL clues from the APK's AXP path map (see ResourceClues.kt).
    val ENTRY_WORDS = listOf("一键完成", "一键领取", "立即参加", "前往参加", "开始挑战", "快速加入", "扫荡", "参加", "前往", "挑战", "进入副本", "进入", "接取", "匹配")
    val CONFIRM_WORDS = listOf("领取奖励", "确定领取", "收下", "领取", "确定", "确认", "继续", "关闭", "返回活动", "退出副本", "离开")
    val AUTO_WORDS = listOf("自动战斗", "托管", "自动")
    val COMPLETE_WORDS = listOf("副本完成", "通关成功", "挑战成功", "恭喜通关", "副本结算", "活动结算", "挑战完成", "副本通关", "通关", "胜利")
    val FAIL_WORDS = listOf("挑战失败", "副本失败", "战斗失败", "次数不足", "次数已用完", "今日次数已满", "今日次数已用尽", "活跃度已满", "活跃已满", "无法参加", "无法参与")
    val POPUP_WORDS = listOf(
        "系统公告", "更新提示", "网络异常", "重新连接", "断线重连", "网络断开", "服务器维护",
        "账号异常", "验证码", "安全验证", "实名认证",
        "防沉迷", "背包已满", "组队失败", "队友离线", "角色死亡", "复活", "掉线", "连接失败"
    )

    /** Red 「已完成」stamp + full 次数/活跃 marks a finished card. */
    val DONE_WORDS = listOf("已完成")
    /** Center reward dialog: 18880绑定元宝 / 使用（3）. */
    val DIALOG_WORDS = listOf("绑定元宝", "使用（", "使用(", "18880绑定", "恭喜获得", "获得奖励", "翻牌")
    val DIALOG_CLOSE_WORDS = listOf("关闭", "确定", "取消", "返回", "跳过")
    /** NPC dialog (田宇) and the accept button. */
    val NPC_WORDS = listOf("领取每日任务", "你可以在我这里领取", "田宇", "铜钱奖励", "交付任务", "提交任务", "任务接取", "任务交付", "领取任务")
    val ACCEPT_WORDS = listOf("领取每日任务", "领取任务", "接取任务", "交付任务", "提交任务")
    /** Team page. */
    val TEAM_WORDS = listOf("队伍信息", "申请列表", "自动组队设置", "组队跟随", "退出队伍", "一键喊话", "转换团队", "当前队伍经验加成", "附近队伍", "快捷组队", "队伍目标", "自动匹配", "一键匹配")
    /** Activity page chrome. */
    val PAGE_WORDS = listOf("活动说明", "等级需求", "参与形式", "活动时间", "活动奖励", "今日活跃值", "每日0点刷新", "客服专区", "活动大厅", "活动日历", "奖励预览", "参与次数", "活动积分", "周常活动")
    /** Game is walking itself; the tool must NOT tap anything. */
    val AUTO_PATH_WORDS = listOf("取消跟随", "跟随中", "自动寻路", "寻路中", "自动战斗中", "托管中")
    val TRACK_WORDS = listOf("组队(", "[每日]", "打探女真族", "找到长白山", "前往长白山", "女真族", "多倍", "马贼", "童立", "苏州", "长白山", "1线", "根据严蕊")
    val BATTLE_WORDS = listOf("自动战斗", "托管中", "BOSS", "血量")

    val LIST_TAB_WORDS = listOf("日常活动", "限时活动", "特别活动", "天外活动", "休闲闲趣", "即将开启", "客服专区")

    /** Real status strings: 次数 1/1, 活跃 15/15, 次数不限, 今日活跃值 135, [每日] …(0/10). */
    val COUNT_WORDS = listOf("次数", "活跃", "今日活跃值", "每日0点刷新", "组队(", "跟随", "多倍", "已完成", "[每日]", "参与次数", "活动积分")

    /** Never tap these. HUD, chat, skills, detail panel, team controls, dialogs. */
    val FORBIDDEN_WORDS = listOf(
        "充值", "累计充值", "累冲", "购买", "礼包", "元宝", "删除", "退出登录", "切换账号", "客服", "分享", "设置",
        "攻略", "推送", "周常", "客服专区",
        "活动说明", "等级需求", "参与形式", "活动时间", "活动奖励", "活动列表",
        "今日活跃值", "每日0点刷新", "即将开启",
        "日常活动", "限时活动", "特别活动", "天外活动", "休闲闲趣",
        "背包", "显示设置", "排行榜", "商城", "福利", "变身", "使用",
        "绑定元宝", "长白山", "苏州", "1线", "和平", "系统", "帮会频道", "世界频道",
        "退出队伍", "一键喊话", "自动组队设置", "转换团队", "队伍信息", "申请列表",
        "当前队伍经验加成", "阵法", "阵眼", "修改", "目标：", "唯我独尊", "田宇",
        "珍兽", "繁殖", "成长率", "洗炼", "珍兽闻名",
        // v5.1: page chrome / team settings inferred from AXP module names.
        "活动大厅", "活动日历", "奖励预览", "活动结果", "活动结算",
        "附近队伍", "快捷组队", "队伍目标", "活动积分", "参与次数"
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
