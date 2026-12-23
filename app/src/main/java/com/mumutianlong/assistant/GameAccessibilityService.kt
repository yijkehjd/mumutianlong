package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.Random
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Main loop: screenshot -> offline OCR -> scene/action decision -> gesture -> verify.
 * Local rules are the primary path; the free vision model is only a fallback for unknown
 * scenes or stalled progress. Nothing here reads game memory or modifies the client.
 */
class GameAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val recognizer by lazy { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }
    private val ai by lazy { AiVisionClient(this) }
    private val scenes by lazy { SceneRecognizer() }
    private val busy = AtomicBoolean(false)
    private val random = Random()
    private lateinit var overlay: OverlayController

    private var currentIndex = 0
    private val runCounts = HashMap<String, Int>()
    private var lastActionAt = 0L
    private var lastActionLabel = ""
    private var lastAiAt = 0L
    private var lastVolumeDown = 0L
    private var stalled = 0
    private var completionCandidate = ""
    private var completionFrames = 0
    private var phaseSince = 0L
    private var lastScene = Scene.UNKNOWN

    private val monitor = object : Runnable {
        override fun run() {
            if (prefsRunning()) capture()
            if (::overlay.isInitialized) overlay.update(statusText())
            handler.postDelayed(this, TaskFlows.CYCLE_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        overlay = OverlayController(this, { toggleRunning() }, { emergencyStop() })
        if (overlay.canShow()) overlay.show() else publish("未授予悬浮窗权限，请在助手中开启")
        publish("无障碍服务已连接，监控循环已启动")
        handler.removeCallbacks(monitor)
        handler.post(monitor)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Polling is driven by monitor; game clients rarely emit useful node events.
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastVolumeDown < 700) {
                emergencyStop()
                lastVolumeDown = 0L
                return true
            }
            lastVolumeDown = now
        }
        return false
    }

    private fun prefs() = getSharedPreferences("assistant_state", MODE_PRIVATE)
    private fun prefsRunning() = prefs().getBoolean("running", false)

    private fun statusText(): String {
        val t = ensureEnabled()
        val state = if (prefsRunning()) "运行中" else "已停止"
        val detail = prefs().getString("last_status", "等待启动").orEmpty()
        return "$state｜${TaskFlows.groupOf(t)}｜${t?.name ?: "无任务"}\n${lastScene.name}｜$detail"
    }

    private fun publish(message: String) {
        prefs().edit().putString("last_status", message)
            .putLong("last_status_at", System.currentTimeMillis()).apply()
    }

    private fun currentTask(): TaskDef? = TaskFlows.ALL.getOrNull(currentIndex)

    /** Skip unchecked tasks so the 13-item checkbox UI directly controls the queue. */
    private fun ensureEnabled(): TaskDef? {
        var guard = 0
        while (guard++ < TaskFlows.ALL.size + 1) {
            val t = TaskFlows.ALL.getOrNull(currentIndex) ?: return null
            if (prefs().getBoolean("task_${t.name}", true)) return t
            currentIndex++
        }
        return null
    }

    private fun advanceTask(reason: String) {
        currentIndex++
        stalled = 0
        completionFrames = 0
        completionCandidate = ""
        phaseSince = 0L
        val next = ensureEnabled()
        if (next == null) {
            prefs().edit().putBoolean("running", false).apply()
            publish("全部已勾选任务执行完毕，自动停止")
        } else {
            publish("切换到：${TaskFlows.groupOf(next)} / ${next.name}（$reason）")
        }
    }

    private fun markRun() {
        val t = currentTask() ?: return
        val n = (runCounts[t.name] ?: 0) + 1
        runCounts[t.name] = n
        prefs().edit().putString("last_completion", "${t.name} 第 $n/${t.dailyLimit} 次")
            .putLong("last_completion_at", System.currentTimeMillis()).apply()
        publish("已记录完成：${t.name} $n/${t.dailyLimit}")
        if (n >= t.dailyLimit) advanceTask("已达每日次数上限")
    }

    private fun toggleRunning() {
        val on = !prefsRunning()
        if (on) {
            currentIndex = 0
            runCounts.clear()
            stalled = 0
            completionFrames = 0
            completionCandidate = ""
            phaseSince = 0L
            overlay.setEmergency(false)
        }
        prefs().edit().putBoolean("running", on)
            .putString("last_status", if (on) "悬浮窗启动" else "悬浮窗停止").apply()
        publish(if (on) "已从悬浮窗启动" else "已从悬浮窗停止")
    }

    private fun emergencyStop() {
        prefs().edit().putBoolean("running", false)
            .putString("last_status", "紧急停止：已冻结所有点击").apply()
        overlay.setEmergency(true)
        publish("紧急停止：已冻结所有点击，单击悬浮窗可重新开始")
    }

    private fun capture() {
        if (Build.VERSION.SDK_INT < 30 || !busy.compareAndSet(false, true)) return
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(s: ScreenshotResult) {
                    var bmp: Bitmap? = null
                    try {
                        val wrapped = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)
                        bmp = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        s.hardwareBuffer.close()
                    } catch (e: Exception) {
                        publish("截图解码失败：${e.message}")
                    }
                    val frame = bmp ?: rootScreencap()
                    if (frame == null) {
                        busy.set(false)
                        inspectNodes()
                    } else {
                        processFrame(frame)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    val frame = rootScreencap()
                    if (frame != null) {
                        processFrame(frame)
                    } else {
                        publish("系统截图失败($errorCode)，已尝试 root screencap 与无障碍文字")
                        busy.set(false)
                        inspectNodes()
                    }
                }
            })
        } catch (e: Exception) {
            busy.set(false)
            publish("截图接口异常：${e.message}")
        }
    }

    /** Root is available on this device, so FLAG_SECURE screens can still be read. */
    private fun rootScreencap(): Bitmap? = try {
        val process = Runtime.getRuntime().exec(arrayOf("su", "-c", "screencap -p"))
        val bmp = BitmapFactory.decodeStream(process.inputStream)
        process.destroy()
        bmp
    } catch (_: Exception) {
        null
    }

    private fun processFrame(frame: Bitmap) {
        val w = frame.width
        val h = frame.height
        recognizer.process(InputImage.fromBitmap(frame, 0))
            .addOnSuccessListener { text ->
                val task = ensureEnabled()
                if (task == null) {
                    frame.recycle(); busy.set(false); return@addOnSuccessListener
                }
                val local = scenes.recognize(text, task, w, h)
                lastScene = local.scene
                if (local.scene != Scene.BATTLE) phaseSince = 0L
                publish("本地：${local.scene.name} / ${task.name} / ${local.target?.text ?: "无可点目标"}")
                when {
                    local.failed -> {
                        frame.recycle(); busy.set(false)
                        publish("检测到不可继续：${local.evidence}")
                        advanceTask("次数或状态不可用")
                    }
                    local.completed -> {
                        frame.recycle(); busy.set(false)
                        noteCompletion("本地:${task.name}:${local.evidence.take(40)}", local.target, w, h)
                    }
                    local.target != null && local.confidence >= TaskFlows.CONFIDENCE_THRESHOLD -> {
                        tapLine(local.target!!, w, h, "本地:${local.target!!.text}")
                        stalled = 0
                        frame.recycle(); busy.set(false)
                    }
                    local.scene == Scene.BATTLE -> {
                        frame.recycle(); busy.set(false)
                        if (phaseSince == 0L) phaseSince = SystemClock.elapsedRealtime()
                        val elapsed = SystemClock.elapsedRealtime() - phaseSince
                        if (elapsed > task.battleTimeoutMs) {
                            publish("战斗超时，切换下一任务")
                            advanceTask("战斗超时")
                        } else {
                            publish("战斗进行中（依靠游戏自动战斗），等待结算")
                        }
                    }
                    shouldUseAi(local) -> callAi(frame, w, h)
                    else -> {
                        frame.recycle(); busy.set(false)
                        stalled++
                        if (stalled >= TaskFlows.STALL_LIMIT) {
                            publish("连续 ${TaskFlows.STALL_LIMIT} 轮无进展，切换下一任务")
                            advanceTask("识别停滞")
                        }
                    }
                }
            }
            .addOnFailureListener {
                publish("本地OCR失败：${it.message}")
                frame.recycle(); busy.set(false)
            }
    }

    private fun noteCompletion(evidence: String, confirmTarget: TextLine?, w: Int, h: Int) {
        if (evidence == completionCandidate) completionFrames++
        else { completionCandidate = evidence; completionFrames = 1 }
        if (completionFrames >= TaskFlows.COMPLETION_FRAMES) {
            markRun()
            confirmTarget?.let { tapLine(it, w, h, "结算确认:${it.text}") }
            completionFrames = 0
            completionCandidate = ""
        } else {
            publish("疑似完成，等待下一帧确认（$completionFrames/${TaskFlows.COMPLETION_FRAMES}）")
        }
    }

    private fun shouldUseAi(local: LocalResult): Boolean {
        if (!ai.available() || !ai.throttleOk()) return false
        if (SystemClock.elapsedRealtime() - lastAiAt < TaskFlows.AI_MIN_INTERVAL_MS) return false
        return local.confidence < TaskFlows.CONFIDENCE_THRESHOLD ||
            local.scene == Scene.UNKNOWN || stalled >= 2
    }

    private fun callAi(frame: Bitmap, w: Int, h: Int) {
        lastAiAt = SystemClock.elapsedRealtime()
        ai.analyze(frame) { result ->
            handler.post {
                frame.recycle()
                if (result.isSuccess) applyAi(result.getOrThrow(), w, h)
                else publish("AI 兜底失败（${result.exceptionOrNull()?.message}），已降级本地规则")
                busy.set(false)
            }
        }
    }

    private fun applyAi(r: AiVisionResult, w: Int, h: Int) {
        publish("AI：${r.scene} / ${r.task} / ${r.completion}，置信度 ${"%.2f".format(r.confidence)}")
        if (r.completion == "failed" && r.confidence >= 0.85) {
            advanceTask("AI判定失败或不可继续")
            return
        }
        if (r.completion == "completed" && r.confidence >= 0.85) {
            noteCompletion("AI:${r.reason}", null, w, h)
        }
        val box = r.target ?: return
        if (r.confidence < 0.80) return
        val dm = resources.displayMetrics
        val x = ((box[0] + box[2]) / 2.0 * w).toFloat() * dm.widthPixels / w
        val y = ((box[1] + box[3]) / 2.0 * h).toFloat() * dm.heightPixels / h
        tap(x, y, "AI:${r.task.ifBlank { r.scene }}")
        stalled = 0
    }

    private fun tapLine(line: TextLine, w: Int, h: Int, label: String) {
        val dm = resources.displayMetrics
        tap(line.box.centerX().toFloat() * dm.widthPixels / w,
            line.box.centerY().toFloat() * dm.heightPixels / h, label)
    }

    private fun tap(x: Float, y: Float, label: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAt < TaskFlows.CLICK_THROTTLE_MS) return
        if (label == lastActionLabel && now - lastActionAt < TaskFlows.SAME_TARGET_THROTTLE_MS) return
        val jx = x + random.nextInt(13) - 6
        val jy = y + random.nextInt(13) - 6
        val path = Path().apply { moveTo(jx, jy) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90)).build()
        if (!dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    lastActionAt = SystemClock.elapsedRealtime()
                    lastActionLabel = label
                    publish("已点击：$label，等待画面变化")
                }
                override fun onCancelled(g: GestureDescription?) { publish("点击被取消：$label") }
            }, null)) {
            publish("系统未接受点击：$label")
        }
    }

    /** Last-resort path when screenshots are unavailable. */
    private fun inspectNodes() {
        val root = rootInActiveWindow ?: return
        try {
            val text = collectText(root)
            if (TaskFlows.COMPLETE_WORDS.any { text.contains(it) }) {
                noteCompletion("无障碍文字完成", null,
                    resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                return
            }
            val task = ensureEnabled() ?: return
            val keyword = (TaskFlows.ENTRY_WORDS + TaskFlows.CONFIRM_WORDS + task.aliases)
                .firstOrNull { text.contains(it) } ?: return
            val node = findClickable(root, keyword) ?: return
            val r = Rect()
            node.getBoundsInScreen(r)
            tap(r.exactCenterX(), r.exactCenterY(), "无障碍节点:$keyword")
            node.recycle()
        } finally {
            root.recycle()
        }
    }

    private fun collectText(node: AccessibilityNodeInfo): String {
        val own = node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()
        val children = (0 until node.childCount).mapNotNull { i ->
            node.getChild(i)?.let { child -> val value = collectText(child); child.recycle(); value }
        }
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
                val parent = current.parent
                current.recycle()
                n = parent
            }
            n?.recycle()
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findClickable(child, keyword)
            child.recycle()
            if (found != null) return found
        }
        return null
    }

    override fun onInterrupt() { publish("无障碍服务中断") }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::overlay.isInitialized) overlay.hide()
        recognizer.close()
        super.onDestroy()
    }
}
