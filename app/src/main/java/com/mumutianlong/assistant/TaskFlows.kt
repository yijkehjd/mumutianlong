package com.mumutianlong.assistant

/** Tunable parameters and the built-in task queue. Edit here to recalibrate without touching the engine. */
object TaskFlows {
    const val CYCLE_MS = 2200L
    const val AI_CYCLE_MS = 3800L
    const val CLICK_THROTTLE_MS = 1500L
    const val SAME_TARGET_THROTTLE_MS = 9000L
    const val AI_MIN_INTERVAL_MS = 4000L
    const val STALL_LIMIT = 12
    const val COMPLETION_FRAMES = 2
    const val CONFIDENCE_THRESHOLD = 0.70f

    val ENTRY_WORDS = listOf("一键完成", "一键领取", "扫荡", "参加", "前往", "挑战", "进入", "接取", "开始挑战", "匹配")
    val CONFIRM_WORDS = listOf("领取奖励", "领取", "确定", "确认", "继续", "关闭", "返回活动", "退出副本", "离开")
    val AUTO_WORDS = listOf("自动战斗", "自动", "托管")
    val COMPLETE_WORDS = listOf("副本完成", "通关成功", "挑战成功", "恭喜通关", "副本结算", "完成副本", "通关", "胜利")
    val FAIL_WORDS = listOf("挑战失败", "副本失败", "战斗失败", "次数不足", "次数已用完", "今日次数已满", "活跃度已满", "无法参加")
    val POPUP_WORDS = listOf("系统公告", "更新提示", "网络异常", "重新连接", "验证码", "安全验证", "实名认证", "防沉迷", "背包已满", "组队失败", "队友离线")
    val LIST_WORDS = listOf("活动列表", "日常活动", "限时活动", "活动", "日常")
    val TEAM_WORDS = listOf("组队", "匹配", "队伍", "申请加入", "跟随", "创建队伍")
    val BATTLE_WORDS = listOf("自动战斗", "托管中", "BOSS", "血量", "技能", "战斗")
    val SETTLEMENT_WORDS = listOf("结算", "通关", "胜利", "奖励", "翻牌", "领取奖励")
    val FORBIDDEN_WORDS = listOf("充值", "购买", "删除", "退出登录", "切换账号", "客服", "分享", "礼包", "元宝")

    /** Fixed order: 每日任务 -> 夺宝马贼 -> 每日副本. */
    val ALL: List<TaskDef> = listOf(
        TaskDef("每日任务", TaskGroup.DAILY, listOf("每日任务", "日常任务"), 1, 0, listOf("一键完成", "一键领取")),
        TaskDef("帮会任务", TaskGroup.DAILY, listOf("帮会任务"), 1, 0),
        TaskDef("科举考试", TaskGroup.DAILY, listOf("科举考试", "科举"), 1, 0),
        TaskDef("江湖历练", TaskGroup.DAILY, listOf("江湖历练"), 1, 0),
        TaskDef("武林悬赏令", TaskGroup.DAILY, listOf("武林悬赏令"), 1, 0),
        TaskDef("夺宝马贼", TaskGroup.BANDIT, listOf("夺宝马贼", "马贼"), 5, 150000),
        TaskDef("珍珑棋局", TaskGroup.DUNGEON, listOf("珍珑棋局"), 2, 180000, listOf("扫荡")),
        TaskDef("燕子坞", TaskGroup.DUNGEON, listOf("燕子坞"), 2, 180000, listOf("扫荡")),
        TaskDef("四绝庄", TaskGroup.DUNGEON, listOf("四绝庄"), 2, 180000, listOf("扫荡")),
        TaskDef("老三环", TaskGroup.DUNGEON, listOf("老三环"), 3, 180000, listOf("扫荡")),
        TaskDef("英雄试炼", TaskGroup.DUNGEON, listOf("英雄试炼"), 3, 180000, listOf("扫荡")),
        TaskDef("缥缈峰", TaskGroup.DUNGEON, listOf("缥缈峰"), 2, 180000, listOf("扫荡")),
        TaskDef("英雄四绝庄", TaskGroup.DUNGEON, listOf("英雄四绝庄"), 2, 180000, listOf("扫荡"))
    )

    fun groupOf(task: TaskDef?) = task?.group?.label ?: "待机"
}
