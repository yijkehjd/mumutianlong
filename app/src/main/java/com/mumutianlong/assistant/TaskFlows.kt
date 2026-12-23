package com.mumutianlong.assistant

/** Business data only: the task queue, keyword lists and timing. No state machine here. */
object TaskFlows {
    const val CYCLE_MS = 2000L
    const val CLICK_INTERVAL_MS = 1400L
    const val AI_MIN_INTERVAL_MS = 4500L
    const val STALL_LIMIT = 10
    const val PREF_TASKS = "enabled_tasks"

    data class Task(val name: String, val group: String, val aliases: List<String>, val limit: Int)

    val ALL: List<Task> = listOf(
        Task("每日任务", "每日任务", listOf("每日任务", "日常任务"), 1),
        Task("帮会任务", "每日任务", listOf("帮会任务"), 1),
        Task("科举考试", "每日任务", listOf("科举考试", "科举"), 1),
        Task("江湖历练", "每日任务", listOf("江湖历练"), 1),
        Task("武林悬赏令", "每日任务", listOf("武林悬赏令", "悬赏令"), 1),
        Task("夺宝马贼", "夺宝马贼", listOf("夺宝马贼", "马贼"), 5),
        Task("珍珑棋局", "每日副本", listOf("珍珑棋局"), 2),
        Task("燕子坞", "每日副本", listOf("燕子坞"), 2),
        Task("四绝庄", "每日副本", listOf("四绝庄"), 2),
        Task("老三环", "每日副本", listOf("老三环"), 3),
        Task("英雄试炼", "每日副本", listOf("英雄试炼"), 3),
        Task("缥缈峰", "每日副本", listOf("缥缈峰"), 2),
        Task("英雄四绝庄", "每日副本", listOf("英雄四绝庄"), 2)
    )

    // Ordered by priority: the first matching keyword wins.
    val ENTRY_WORDS = listOf("一键完成", "一键领取", "扫荡", "参加", "前往", "挑战", "进入副本", "进入", "接取", "匹配")
    val CONFIRM_WORDS = listOf("领取奖励", "领取", "确定", "确认", "继续", "关闭", "返回活动", "退出副本", "离开")
    val AUTO_WORDS = listOf("自动战斗", "托管", "自动")
    val COMPLETE_WORDS = listOf("副本完成", "通关成功", "挑战成功", "恭喜通关", "副本结算", "通关", "胜利", "已完成")
    val FAIL_WORDS = listOf("挑战失败", "副本失败", "战斗失败", "次数不足", "次数已用完", "今日次数已满", "活跃度已满", "无法参加")
    val POPUP_WORDS = listOf("系统公告", "更新提示", "网络异常", "重新连接", "验证码", "安全验证", "实名认证", "防沉迷", "背包已满", "组队失败", "队友离线")
    val FORBIDDEN_WORDS = listOf("充值", "购买", "礼包", "元宝", "删除", "退出登录", "切换账号", "客服", "分享", "设置")

    fun containsAny(text: String, words: List<String>): Boolean {
        for (w in words) if (text.contains(w)) return true
        return false
    }
}
