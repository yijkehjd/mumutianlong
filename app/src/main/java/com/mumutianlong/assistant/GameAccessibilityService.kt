package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * First task-click implementation.
 *
 * It only clicks a visible, enabled accessibility node whose text matches a
 * user-enabled task name. It does not use guessed screen coordinates.
 */
class GameAccessibilityService : AccessibilityService() {
    private var lastClickedTask: String? = null
    private var lastClickAt = 0L
    private var lastForegroundPackage: String? = null

    private val taskKeywords = linkedMapOf(
        "每日任务" to listOf("每日任务"),
        "夺宝马贼" to listOf("夺宝马贼", "马贼"),
        "燕子坞" to listOf("燕子坞"),
        "四绝庄" to listOf("四绝庄"),
        "老三环" to listOf("老三环"),
        "珍珑棋局" to listOf("珍珑棋局"),
        "科举考试" to listOf("科举考试", "科举"),
        "帮会任务" to listOf("帮会任务"),
        "英雄试炼" to listOf("英雄试炼"),
        "江湖历练" to listOf("江湖历练"),
        "武林悬赏令" to listOf("武林悬赏令"),
        "缥缈峰" to listOf("缥缈峰"),
        "英雄四绝庄" to listOf("英雄四绝庄")
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val prefs = getSharedPreferences("assistant_state", MODE_PRIVATE)
        if (!prefs.getBoolean("running", false)) return
        if (event.packageName == packageName) return

        val foreground = event.packageName?.toString()
        if (foreground != lastForegroundPackage) {
            lastForegroundPackage = foreground
            lastClickedTask = null
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < 1800L) return

        val root = rootInActiveWindow ?: return
        val selectedTask = taskKeywords.entries.firstOrNull { (task, keywords) ->
            prefs.getBoolean("task_$task", true) &&
                keywords.any { keyword -> containsVisibleText(root, keyword) }
        } ?: run {
            lastClickedTask = null
            return
        }

        if (selectedTask.key == lastClickedTask && now - lastClickAt < 12000L) return

        val clicked = selectedTask.value.asSequence()
            .mapNotNull { keyword -> findClickableMatch(root, keyword) }
            .firstOrNull()
            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true

        if (clicked) {
            lastClickedTask = selectedTask.key
            lastClickAt = now
        }
    }

    private fun containsVisibleText(node: AccessibilityNodeInfo, keyword: String): Boolean {
        if (!node.isVisibleToUser) return false
        val ownText = node.text?.toString().orEmpty() + node.contentDescription?.toString().orEmpty()
        if (ownText.contains(keyword)) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (containsVisibleText(child, keyword)) return true
        }
        return false
    }

    private fun findClickableMatch(node: AccessibilityNodeInfo, keyword: String): AccessibilityNodeInfo? {
        if (!node.isVisibleToUser) return null
        val ownText = node.text?.toString().orEmpty() + node.contentDescription?.toString().orEmpty()
        if (ownText.contains(keyword)) {
            var candidate: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            var depth = 0
            while (candidate != null && depth < 5) {
                if (candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable) {
                    return candidate
                }
                val parent = candidate.parent
                candidate.recycle()
                candidate = parent
                depth++
            }
            candidate?.recycle()
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findClickableMatch(child, keyword)
            child.recycle()
            if (match != null) return match
        }
        return null
    }

    override fun onInterrupt() {
        lastClickedTask = null
    }
}
