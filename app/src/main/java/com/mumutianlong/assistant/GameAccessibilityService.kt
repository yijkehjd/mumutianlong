package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

class GameAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val recognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    private val ai by lazy { AiVisionClient(this) }
    private val busy = AtomicBoolean(false)
    private var scheduled = false
    private var lastActionAt = 0L
    private var lastAction = ""
    private var completionCandidate = ""
    private var completionFrames = 0

    private val taskKeywords = linkedMapOf(
        "每日任务" to listOf("每日任务"), "帮会任务" to listOf("帮会任务"),
        "夺宝马贼" to listOf("夺宝马贼", "马贼"), "珍珑棋局" to listOf("珍珑棋局"),
        "燕子坞" to listOf("燕子坞"), "四绝庄" to listOf("四绝庄"),
        "老三环" to listOf("老三环"), "科举考试" to listOf("科举考试", "科举"),
        "英雄试炼" to listOf("英雄试炼"), "江湖历练" to listOf("江湖历练"),
        "武林悬赏令" to listOf("武林悬赏令"), "缥缈峰" to listOf("缥缈峰"),
        "英雄四绝庄" to listOf("英雄四绝庄")
    )
    private val completionWords = listOf("副本完成", "通关成功", "挑战成功", "恭喜通关", "副本结算", "完成副本")

    // Poll independently of game accessibility events. Many games expose little or no
    // accessibility text/events, so event-only scanning can leave Start apparently idle.
    private val monitor = object : Runnable {
        override fun run() {
            if (prefsRunning()) {
                if (Build.VERSION.SDK_INT >= 30) capture() else inspectNodes()
            }
            handler.postDelayed(this, 2500)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        publish("无障碍服务已连接，监控循环已启动")
        handler.removeCallbacks(monitor)
        handler.post(monitor)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName == packageName) return
        if (!prefsRunning()) return
        if (Build.VERSION.SDK_INT >= 30) schedule(700) else inspectNodes()
    }

    private fun prefs() = getSharedPreferences("assistant_state", MODE_PRIVATE)
    private fun prefsRunning() = prefs().getBoolean("running", false)

    private fun schedule(delay: Long) {
        if (scheduled) return
        scheduled = true
        handler.postDelayed({
            scheduled = false
            if (prefsRunning()) capture()
        }, delay)
    }

    private fun capture() {
        if (Build.VERSION.SDK_INT < 30 || !busy.compareAndSet(false, true)) return
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(s: ScreenshotResult) {
                    var bitmap: Bitmap? = null
                    try {
                        val wrapped = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)
                        bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        s.hardwareBuffer.close()
                        if (bitmap == null) {
                            busy.set(false); inspectNodes(); schedule(2500); return
                        }
                        val frame = bitmap
                        if (prefs().getBoolean("ai_enabled", false) && AiKeyStore(this@GameAccessibilityService).read().isNotBlank()) {
                            ai.analyze(frame) { result ->
                                runOnUiThread {
                                    if (result.isSuccess) {
                                        handleAi(result.getOrThrow(), frame.width, frame.height)
                                        frame.recycle()
                                        busy.set(false)
                                        schedule(3500)
                                    } else {
                                        publish("AI分析失败，回退本地OCR：${result.exceptionOrNull()?.message}")
                                        runLocalOcr(frame) {
                                            frame.recycle()
                                            busy.set(false)
                                            schedule(2200)
                                        }
                                    }
                                }
                            }
                        } else {
                            runLocalOcr(frame) { frame.recycle(); busy.set(false); schedule(2200) }
                        }
                    } catch (e: Exception) {
                        bitmap?.recycle(); busy.set(false)
                        publish("截图处理失败：${e.message}")
                    }
                }
                override fun onFailure(errorCode: Int) {
                    busy.set(false); publish("系统截图失败($errorCode)，尝试无障碍文字")
                    inspectNodes(); schedule(3500)
                }
            })
        } catch (e: Exception) {
            busy.set(false); publish("截图接口异常：${e.message}")
        }
    }

    private fun runOnUiThread(block: () -> Unit) = handler.post(block)

    private fun runLocalOcr(bitmap: Bitmap, done: (() -> Unit)? = null) {
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { analyzeOcr(it, bitmap.width, bitmap.height) }
            .addOnFailureListener { publish("本地OCR失败：${it.message}") }
            .addOnCompleteListener { done?.invoke() }
    }

    private fun analyzeOcr(result: Text, width: Int, height: Int) {
        val lines = result.textBlocks.flatMap { it.lines }
        val all = lines.joinToString(" ") { it.text }
        val completion = completionWords.firstOrNull { all.contains(it) }
        if (completion != null) {
            recordCompletion(completion, "本地OCR")
            return
        }
        val chosen = taskKeywords.entries.firstOrNull { (name, aliases) ->
            prefs().getBoolean("task_$name", true) && lines.any { line -> aliases.any { line.text.contains(it) } }
        } ?: run { publish("本地OCR：未发现待执行任务"); return }
        val title = lines.firstOrNull { l -> chosen.value.any { l.text.contains(it) } } ?: return
        val button = lines.filter { it.text.contains("参加") || it.text.contains("前往") }
            .minByOrNull { kotlin.math.abs((it.boundingBox?.centerY() ?: Int.MAX_VALUE) - (title.boundingBox?.centerY() ?: 0)) }
            ?.takeIf { kotlin.math.abs((it.boundingBox?.centerY() ?: 0) - (title.boundingBox?.centerY() ?: 0)) < height * .14 }
        val rect = button?.boundingBox ?: title.boundingBox ?: return
        tap(rect.centerX().toFloat() * resources.displayMetrics.widthPixels / width,
            rect.centerY().toFloat() * resources.displayMetrics.heightPixels / height, chosen.key)
    }

    private fun handleAi(result: AiVisionResult, width: Int, height: Int) {
        publish("AI：${result.scene} / ${result.task} / ${result.completion}，置信度 ${"%.2f".format(result.confidence)}")
        if (result.completion == "completed" && result.confidence >= .85) {
            recordCompletion(result.reason.ifBlank { "AI确认副本完成" }, "AI")
            return
        }
        if (result.completion == "failed" && result.confidence >= .9) {
            publish("AI识别到可能失败：${result.reason}；暂停自动点击")
            prefs().edit().putBoolean("running", false).apply()
            return
        }
        val box = result.target ?: return
        if (result.confidence < .88 || result.completion != "playing" && result.scene == "未知") return
        val x = ((box[0] + box[2]) / 2.0 * width).toFloat() * resources.displayMetrics.widthPixels / width
        val y = ((box[1] + box[3]) / 2.0 * height).toFloat() * resources.displayMetrics.heightPixels / height
        tap(x, y, "AI目标：${result.task.ifBlank { result.scene }}")
    }

    private fun recordCompletion(evidence: String, source: String) {
        if (evidence == completionCandidate) completionFrames++ else {
            completionCandidate = evidence
            completionFrames = 1
        }
        if (completionFrames >= 2) {
            prefs().edit().putString("last_completion", evidence).putLong("last_completion_at", System.currentTimeMillis()).apply()
            publish("已检测到副本完成（$source）：$evidence。请确认领奖界面")
        } else publish("疑似副本完成，等待下一帧确认")
    }

    private fun tap(x: Float, y: Float, label: String) {
        if (SystemClock.elapsedRealtime() - lastActionAt < 2800 || label == lastAction && SystemClock.elapsedRealtime() - lastActionAt < 12000) return
        val p = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 90)).build()
        if (!dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                lastActionAt = SystemClock.elapsedRealtime(); lastAction = label; publish("已点击：$label，等待画面变化")
            }
            override fun onCancelled(gestureDescription: GestureDescription?) { publish("点击取消：$label") }
        }, null)) publish("系统未接受点击：$label")
    }

    private fun inspectNodes() {
        val root = rootInActiveWindow ?: return
        try {
            val text = collectText(root)
            val completed = completionWords.firstOrNull { text.contains(it) }
            if (completed != null) { recordCompletion(completed, "无障碍文字"); return }
            val entry = taskKeywords.entries.firstOrNull { (name, aliases) ->
                prefs().getBoolean("task_$name", true) && aliases.any { text.contains(it) }
            } ?: return
            val node = entry.value.asSequence().mapNotNull { findClickable(root, it) }.firstOrNull() ?: return
            val r = Rect(); node.getBoundsInScreen(r)
            tap(r.exactCenterX(), r.exactCenterY(), entry.key)
            node.recycle()
        } finally { root.recycle() }
    }

    private fun collectText(node: AccessibilityNodeInfo): String {
        val own = node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()
        val children = (0 until node.childCount).mapNotNull { i -> node.getChild(i)?.let { child ->
            val value = collectText(child); child.recycle(); value
        } }
        return (listOf(own) + children).joinToString(" ")
    }

    private fun findClickable(node: AccessibilityNodeInfo, keyword: String): AccessibilityNodeInfo? {
        if (!node.isVisibleToUser) return null
        val own = node.text?.toString().orEmpty() + node.contentDescription?.toString().orEmpty()
        if (own.contains(keyword)) {
            var n: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            repeat(5) {
                val current = n ?: return@repeat
                if (current.isClickable && current.isEnabled) return current
                val parent = current.parent; current.recycle(); n = parent
            }
            n?.recycle()
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findClickable(child, keyword); child.recycle()
            if (found != null) return found
        }
        return null
    }

    private fun publish(message: String) {
        prefs().edit().putString("last_status", message).putLong("last_status_at", System.currentTimeMillis()).apply()
    }

    override fun onInterrupt() { publish("无障碍服务中断") }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); recognizer.close(); super.onDestroy() }
}
