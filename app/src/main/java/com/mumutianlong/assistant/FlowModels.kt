package com.mumutianlong.assistant

import android.graphics.Rect

/** The three task groups requested by the user, executed in this order. */
enum class TaskGroup(val label: String) {
    DAILY("每日任务"),
    BANDIT("夺宝马贼"),
    DUNGEON("每日副本")
}

enum class Scene {
    UNKNOWN, ACTIVITY_LIST, TASK_DETAIL, TEAM, LOADING, BATTLE, SETTLEMENT, REWARD, POPUP
}

data class TaskDef(
    val name: String,
    val group: TaskGroup,
    val aliases: List<String>,
    val dailyLimit: Int,
    val battleTimeoutMs: Long,
    val sweepWords: List<String> = emptyList()
)

/** One OCR line with its bounding box in screenshot pixels. */
data class TextLine(val text: String, val box: Rect)

data class LocalResult(
    val scene: Scene,
    val task: TaskDef?,
    val target: TextLine?,
    val completed: Boolean,
    val failed: Boolean,
    val popup: Boolean,
    val evidence: String,
    val confidence: Float
)
