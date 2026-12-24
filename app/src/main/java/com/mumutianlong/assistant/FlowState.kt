package com.mumutianlong.assistant

/** Where the engine thinks it is inside one task attempt. */
enum class Phase(val label: String) {
    LIST("回到活动页"),
    CARD("定位任务卡片"),
    ACCEPT("接取任务"),
    FIELD("野外自动"),
    BATTLE("副本战斗"),
    SETTLEMENT("结算领奖"),
    RETURN("返回列表");

    companion object {
        fun from(name: String?): Phase = values().firstOrNull { it.name == name } ?: LIST
    }
}

/** Scene names produced by Brain.scene() and consumed by the UI / close coordinates. */
object Scenes {
    const val LIST = "活动列表"
    const val NPC = "NPC对话"
    const val TEAM = "组队界面"
    const val FIELD = "野外寻路"
    const val BATTLE = "副本战斗"
    const val SETTLEMENT = "结算奖励"
    const val REWARD = "奖励弹窗"
    const val POPUP = "异常提示"
    const val UNKNOWN = "未知界面"

    // ── 细分线索标签（仅用于日志，不参与 closeFor 坐标选择）──────────
    // Derived from assets/AxpMap.db module names; see ResourceClues.kt.
    const val D_MAZEI = "马贼任务"
    const val D_ACCEPT = "任务接取"
    const val D_DUNGEON = "副本入口"
    const val D_TEAM = "组队目标"
    const val D_REWARD = "活动奖励"
    const val D_ACTIVITY = "活动大厅"
    const val D_FIELD = "野外寻路"

    val DETAILS = listOf(D_MAZEI, D_ACCEPT, D_DUNGEON, D_TEAM, D_REWARD, D_ACTIVITY, D_FIELD)
}
