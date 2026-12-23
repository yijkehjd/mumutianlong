package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Version 1 OCR-assisted task entry automation.
 * Only interacts with visible text targets that OCR positively identifies.
 * Unknown dialogs and combat controls are deliberately not guessed.
 */
class GameAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val captureBusy = AtomicBoolean(false)
    private var lastActionAt = 0L
    private var lastActionLabel = ""
    private var lastFrameSignature = ""
    private var stableFrames = 0
    private var scanScheduled = false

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

    override fun onServiceConnected() {
        super.onServiceConnected()
        publish("无障碍服务已连接")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val prefs = getSharedPreferences("assistant_state", MODE_PRIVATE)
        if (!prefs.getBoolean("running", false)) return
        if (event.packageName == packageName) return
        if (Build.VERSION.SDK_INT >= 30) scheduleScan(900L)
        else scanAccessibilityTree()
    }

    private fun scheduleScan(delay: Long) {
        if (scanScheduled) return
        scanScheduled = true
        mainHandler.postDelayed({
            scanScheduled = false
            if (getSharedPreferences("assistant_state", MODE_PRIVATE).getBoolean("running", false)) {
                captureAndRecognize()
            }
        }, delay)
    }

    private fun captureAndRecognize() {
        if (Build.VERSION.SDK_INT < 30 || !captureBusy.compareAndSet(false, true)) return
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hardware = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hardware, screenshot.colorSpace)
                        val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        hardware.close()
                        if (bitmap == null) {
                            captureBusy.set(false)
                            publish("截图不可用，改用无障碍文字识别")
                            scanAccessibilityTree()
                            return
                        }
                        recognizer.process(InputImage.fromBitmap(bitmap, 0))
                            .addOnSuccessListener { result -> analyzeText(result, bitmap.width, bitmap.height) }
                            .addOnFailureListener { publish("OCR识别失败：${it.localizedMessage ?: "未知错误"}") }
                            .addOnCompleteListener {
                                bitmap.recycle()
                                captureBusy.set(false)
                                scheduleScan(2200L)
                            }
                    } catch (e: Exception) {
                        captureBusy.set(false)
                        publish("截图处理异常：${e.localizedMessage ?: "未知错误"}")
                    }
                }

                override fun onFailure(errorCode: Int) {
                    captureBusy.set(false)
                    publish("系统截图失败（代码 $errorCode），尝试读取无障碍文字")
                    scanAccessibilityTree()
                    scheduleScan(3500L)
                }
            })
        } catch (e: Exception) {
            captureBusy.set(false)
            publish("无法启动屏幕识别：${e.localizedMessage ?: "API不支持"}")
        }
    }

    private data class OcrLine(val text: String, val box: Rect)

    private fun analyzeText(result: Text, imageWidth: Int, imageHeight: Int) {
        if (!getSharedPreferences("assistant_state", MODE_PRIVATE).getBoolean("running", false)) return
        val lines = result.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val box = line.boundingBox
                if (box == null || line.text.isBlank()) null else OcrLine(line.text.trim(), Rect(box))
            }
        }
        if (lines.isEmpty()) {
            publish("屏幕识别中：未发现可读文字")
            return
        }
        val signature = lines.joinToString("|") { it.text }
        if (signature == lastFrameSignature) stableFrames++ else {
            lastFrameSignature = signature
            stableFrames = 0
        }
        if (SystemClock.elapsedRealtime() - lastActionAt < 2200L) return

        val prefs = getSharedPreferences("assistant_state", MODE_PRIVATE)
        val selected = taskKeywords.entries.firstOrNull { (task, aliases) ->
            prefs.getBoolean("task_$task", true) &&
                lines.any { line -> aliases.any { line.text.contains(it) } }
        }
        if (selected == null) {
            publish("屏幕识别正常：等待已勾选任务出现")
            return
        }

        val titleLine = lines.firstOrNull { line ->
            selected.value.any { line.text.contains(it) }
        } ?: return

        // Prefer a visible “参加” button on the same activity-card row.
        val participate = lines.filter { it.text.contains("参加") || it.text.contains("前往") }
            .minByOrNull { line ->
                val dy = kotlin.math.abs(line.box.centerY() - titleLine.box.centerY())
                val dxPenalty = if (line.box.centerX() > titleLine.box.centerX()) 0 else imageWidth
                dy * 3 + dxPenalty
            }?.takeIf {
                kotlin.math.abs(it.box.centerY() - titleLine.box.centerY()) < imageHeight * 0.13
            }

        val target = participate?.box ?: titleLine.box
        val label = if (participate != null) "${selected.key} · ${participate.text}" else selected.key
        if (label == lastActionLabel && SystemClock.elapsedRealtime() - lastActionAt < 15000L) return

        val metrics = resources.displayMetrics
        val x = target.centerX().toFloat() * metrics.widthPixels / imageWidth
        val y = target.centerY().toFloat() * metrics.heightPixels / imageHeight
        dispatchTap(x, y, label)
    }

    private fun dispatchTap(x: Float, y: Float, label: String) {
        if (Build.VERSION.SDK_INT < 24) return
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 90))
            .build()
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                lastActionAt = SystemClock.elapsedRealtime()
                lastActionLabel = label
                publish("已点击：$label（等待界面变化）")
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                publish("点击被系统取消：$label")
            }
        }, null)
        if (!accepted) publish("系统未接受点击：$label")
    }

    private fun scanAccessibilityTree() {
        val root = rootInActiveWindow ?: return
        val prefs = getSharedPreferences("assistant_state", MODE_PRIVATE)
        val task = taskKeywords.entries.firstOrNull { (name, aliases) ->
            prefs.getBoolean("task_$name", true) && aliases.any { containsText(root, it) }
        } ?: return
        val node = task.value.asSequence().mapNotNull { findClickable(root, it) }.firstOrNull()
        if (node != null && SystemClock.elapsedRealtime() - lastActionAt > 2500L) {
            val rect = Rect()
            node.getBoundsInScreen(rect)
            dispatchTap(rect.exactCenterX(), rect.exactCenterY(), task.key)
            node.recycle()
        }
        root.recycle()
    }

    private fun containsText(node: AccessibilityNodeInfo, keyword: String): Boolean {
        if (!node.isVisibleToUser) return false
        if ((node.text?.toString().orEmpty() + node.contentDescription?.toString().orEmpty()).contains(keyword)) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = containsText(child, keyword)
            child.recycle()
            if (found) return true
        }
        return false
    }

    private fun findClickable(node: AccessibilityNodeInfo, keyword: String): AccessibilityNodeInfo? {
        if (!node.isVisibleToUser) return null
        val text = node.text?.toString().orEmpty() + node.contentDescription?.toString().orEmpty()
        if (text.contains(keyword)) {
            var current: AccessibilityNodeInfo? = AccessibilityNodeInfo.obtain(node)
            repeat(6) {
                if (current == null) return@repeat
                if (current!!.isClickable && current!!.isEnabled && current!!.isVisibleToUser) return current
                val parent = current!!.parent
                current!!.recycle()
                current = parent
            }
            current?.recycle()
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val match = findClickable(child, keyword)
            child.recycle()
            if (match != null) return match
        }
        return null
    }

    private fun publish(message: String) {
        getSharedPreferences("assistant_state", MODE_PRIVATE).edit()
            .putString("last_status", message)
            .putLong("last_status_at", System.currentTimeMillis())
            .apply()
    }

    override fun onInterrupt() { publish("无障碍服务中断") }

    override fun onDestroy() {
        recognizer.close()
        super.onDestroy()
    }
}
