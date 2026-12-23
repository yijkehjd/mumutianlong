package com.mumutianlong.assistant

import android.graphics.Rect
import com.google.mlkit.vision.text.Text
import kotlin.math.abs

/** Offline recognition: Chinese OCR -> scene, completion state and one safe click target. */
class SceneRecognizer {

    fun recognize(text: Text, current: TaskDef?, width: Int, height: Int): LocalResult {
        val lines: List<TextLine> = text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                line.boundingBox?.let { TextLine(line.text.trim(), Rect(it)) }
            }
        }.filter { it.text.isNotBlank() }
        val all = lines.joinToString(" ") { it.text }

        val popup = TaskFlows.POPUP_WORDS.any { all.contains(it) }
        val completed = TaskFlows.COMPLETE_WORDS.any { all.contains(it) }
        val failed = TaskFlows.FAIL_WORDS.any { all.contains(it) }

        val scene = when {
            popup -> Scene.POPUP
            completed || TaskFlows.SETTLEMENT_WORDS.any { all.contains(it) } -> Scene.SETTLEMENT
            TaskFlows.BATTLE_WORDS.any { all.contains(it) } -> Scene.BATTLE
            TaskFlows.TEAM_WORDS.any { all.contains(it) } -> Scene.TEAM
            TaskFlows.LIST_WORDS.any { all.contains(it) } ||
                TaskFlows.ALL.count { t -> t.aliases.any { all.contains(it) } } >= 2 -> Scene.ACTIVITY_LIST
            current != null && current.aliases.any { all.contains(it) } -> Scene.TASK_DETAIL
            else -> Scene.UNKNOWN
        }

        val target = pickTarget(scene, lines, current, height, all)
        val confidence = when {
            target != null && scene != Scene.UNKNOWN -> 0.90f
            scene == Scene.BATTLE -> 0.80f
            scene != Scene.UNKNOWN -> 0.60f
            else -> 0.20f
        }
        return LocalResult(scene, current, target, completed, failed, popup,
            "场景=${scene.name} 目标=${target?.text ?: "无"} 文字=${all.take(80)}", confidence)
    }

    private fun pickTarget(
        scene: Scene, lines: List<TextLine>, current: TaskDef?, height: Int, all: String
    ): TextLine? {
        val safe = lines
            .filter { l -> TaskFlows.FORBIDDEN_WORDS.none { l.text.contains(it) } }
            .filter { l -> l.box.centerY().toFloat() > height * 0.05f }
        fun match(words: List<String>): TextLine? =
            safe.firstOrNull { l -> words.any { l.text.contains(it) } }

        return when (scene) {
            Scene.POPUP -> match(listOf("关闭", "确定", "取消", "重新连接", "返回"))
            Scene.SETTLEMENT -> match(TaskFlows.CONFIRM_WORDS)
            Scene.BATTLE -> if (all.contains("托管中") || all.contains("自动战斗中")) null else match(TaskFlows.AUTO_WORDS)
            Scene.TEAM -> match(TaskFlows.ENTRY_WORDS + TaskFlows.CONFIRM_WORDS)
            Scene.ACTIVITY_LIST -> {
                val title = current?.let { t -> safe.firstOrNull { l -> t.aliases.any { l.text.contains(it) } } }
                if (title != null) {
                    val sameRow = safe
                        .filter { line: TextLine -> TaskFlows.ENTRY_WORDS.any { line.text.contains(it) } }
                        .filter { line: TextLine -> abs(line.box.centerY() - title.box.centerY()).toFloat() < height * 0.16f }
                        .filter { line: TextLine -> line.box.centerX() >= title.box.left }
                        .minByOrNull { line: TextLine -> abs(line.box.centerY() - title.box.centerY()) }
                    sameRow ?: match(TaskFlows.ENTRY_WORDS) ?: title
                } else {
                    val next = TaskFlows.ALL.firstOrNull { t -> safe.any { l -> t.aliases.any { l.text.contains(it) } } }
                    val t = next?.let { safe.firstOrNull { l -> it.aliases.any { l.text.contains(it) } } }
                    t ?: match(TaskFlows.ENTRY_WORDS)
                }
            }
            Scene.TASK_DETAIL -> match(TaskFlows.ENTRY_WORDS + current?.sweepWords.orEmpty())
                ?: current?.let { t -> safe.firstOrNull { l -> t.aliases.any { l.text.contains(it) } } }
            else -> match(TaskFlows.ENTRY_WORDS + TaskFlows.CONFIRM_WORDS)
        }
    }
}
