package com.mumutianlong.assistant

/**
 * UI wording clues derived from a READ-ONLY static resource inspection of the game APK
 * (version 1.137.2.2, Unity 2017.4.40f1 / IL2CPP / NGUI + Lua).
 *
 * Source: assets/AxpMap.db - the plaintext AXP path map (6,569 entries), plus the
 * 4,354 MonoScript class names in data.unity3d. The AXP payload itself is encrypted,
 * so these are NAME-LEVEL clues only: no UI sprite, no layout, no literal UI string
 * was extracted. Nothing here comes from decompiling code or reading game memory.
 *
 * Use: broaden OCR keyword matching and produce a finer-grained scene label for the
 * log. The 9 primary Scenes values are deliberately left unchanged so that
 * UiCalibration.closeFor() keeps working.
 */
object ResourceClues {

    const val GAME_VERSION = "1.137.2.2"
    const val ENGINE = "Unity 2017.4.40f1 / IL2CPP / NGUI + Lua"
    const val AXPK_ENTRIES = 6569
    const val UNITY_OBJECTS = 486986

    /** Representative Lua modules confirming the activity -> join -> field -> reward flow. */
    val MODULES = listOf(
        "UI/task/TaskListUI.lua", "UI/task/TaskPageUI.lua",
        "UI/task/MissionAcceptSubmitUI.lua", "UI/task/MissionCircleSelectUI.lua",
        "UI/task/MaZeiModule.lua", "UI/task/MissionMaZei.lua",
        "UI/task/SiJueZhuangClickUI.lua", "UI/task/YanZiWuClickUI.lua",
        "UI/activity/ActivityEnterUI.lua", "UI/activity/ActivityLobbyUI.lua",
        "UI/activity/ActivityWeeklyUI.lua", "UI/activity/ActivityResult.lua",
        "UI/activity/ActivityRewardUI.lua", "UI/Team/TeamMainUI.lua",
        "UI/Team/ContentTeam.lua", "UI/Team/TeamTarget.lua",
        "Define/UIPath.lua", "Define/UILayer.lua", "Util/UIManager.lua"
    )

    /** 马贼：UI/task/MaZei* 系列。 */
    val MAZEI = listOf("夺宝马贼", "马贼", "马贼宝箱", "多倍", "惊喜箱", "经验宝箱")

    /** 接取/交付：MissionAcceptSubmitUI / MissionCircleSelectUI / NPC 田宇。 */
    val ACCEPT = listOf(
        "领取每日任务", "接取任务", "交付任务", "提交任务", "领取任务",
        "任务接取", "任务交付", "交付", "田宇"
    )

    /** 活动页 chrome：ActivityEnterUI / ActivityLobbyUI / ActivityWeeklyUI。 */
    val ACTIVITY = listOf(
        "活动大厅", "活动入口", "周常活动", "活动日历", "活动说明", "等级需求",
        "参与形式", "活动时间", "活动奖励", "奖励预览", "参与次数", "活动积分"
    )

    /** 特别活动 10 项 + 已确认的副本点击入口模块。 */
    val DUNGEON = listOf(
        "天命四绝庄", "燕子坞", "四绝庄", "老三环", "缥缈峰", "英雄缥缈峰",
        "天阙争锋", "决战少室山", "膜拜城主", "反贼入侵"
    )

    /** 组队页：TeamMainUI / ContentTeam / TeamTarget。 */
    val TEAM = listOf(
        "组队", "队伍", "匹配", "队伍信息", "申请列表", "自动组队设置",
        "组队跟随", "快捷组队", "附近队伍", "队伍目标", "转换团队",
        "一键喊话", "当前队伍经验加成", "目标："
    )

    /** 单个出现即可确认组队页的强特征词。 */
    val TEAM_STRONG = listOf(
        "队伍信息", "申请列表", "自动组队设置", "组队跟随", "退出队伍",
        "一键喊话", "转换团队", "当前队伍经验加成", "附近队伍", "快捷组队", "队伍目标"
    )

    /** 奖励/结算弹窗：ActivityResult / ActivityRewardUI。 */
    val REWARD = listOf(
        "绑定元宝", "使用（", "使用(", "恭喜获得", "获得奖励", "奖励",
        "活动奖励", "活动结果", "活动结算", "翻牌", "领取奖励"
    )

    /** 野外自动寻路 / 跟随。 */
    val FIELD = listOf(
        "取消跟随", "跟随中", "自动寻路", "寻路中", "自动战斗中", "托管中",
        "打探女真族", "找到长白山", "前往长白山", "1线", "长白山", "苏州", "童立"
    )

    /** 不希望被点击的页面标题/设置项（补充 FORBIDDEN_WORDS）。 */
    val CHROME = listOf(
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

    /** A finer-grained label for logging only; null when no clue matches. */
    fun detail(raw: String): String? = when {
        containsAny(raw, MAZEI) -> Scenes.D_MAZEI
        containsAny(raw, ACCEPT) -> Scenes.D_ACCEPT
        countAny(raw, DUNGEON) >= 2 -> Scenes.D_DUNGEON
        containsAny(raw, TEAM_STRONG) -> Scenes.D_TEAM
        containsAny(raw, REWARD) -> Scenes.D_REWARD
        containsAny(raw, ACTIVITY) -> Scenes.D_ACTIVITY
        countAny(raw, FIELD) >= 2 -> Scenes.D_FIELD
        else -> null
    }
}
