package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Compatibility channel only: gestures + screenshots when root shell is unavailable.
 * It contains no task logic at all, so it cannot fail the way v2's monolithic service did.
 */
class TapAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile private var instance: TapAccessibilityService? = null
        fun ready(): Boolean = instance != null

        fun tap(x: Int, y: Int): String {
            val s = instance ?: return "无障碍服务未连接"
            return try {
                val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
                val stroke = GestureDescription.StrokeDescription(path, 0L, 64L)
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                val latch = CountDownLatch(1)
                var ok = false
                s.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { ok = true; latch.countDown() }
                    override fun onCancelled(g: GestureDescription?) { latch.countDown() }
                }, Handler(Looper.getMainLooper()))
                latch.await(4, TimeUnit.SECONDS)
                if (ok) "ok:无障碍手势" else "无障碍手势未完成或被取消"
            } catch (e: Exception) { "无障碍手势异常：${e.message}" }
        }

        fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): String {
            val s = instance ?: return "无障碍服务未连接"
            return try {
                val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
                val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.toLong())
                val gesture = GestureDescription.Builder().addStroke(stroke).build()
                val latch = CountDownLatch(1)
                var ok = false
                s.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) { ok = true; latch.countDown() }
                    override fun onCancelled(g: GestureDescription?) { latch.countDown() }
                }, Handler(Looper.getMainLooper()))
                latch.await(5, TimeUnit.SECONDS)
                if (ok) "ok:无障碍滑动" else "无障碍滑动未完成"
            } catch (e: Exception) { "无障碍滑动异常：${e.message}" }
        }

        fun screenshot(): Bitmap? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
            val s = instance ?: return null
            val box = AtomicReference<Bitmap?>(null)
            val latch = CountDownLatch(1)
            return try {
                s.takeScreenshot(Display.DEFAULT_DISPLAY, s.mainExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                            try {
                                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                box.set(hw?.copy(Bitmap.Config.ARGB_8888, false))
                            } catch (_: Exception) {}
                            latch.countDown()
                        }
                        override fun onFailure(errorCode: Int) { latch.countDown() }
                    })
                latch.await(6, TimeUnit.SECONDS)
                box.get()
            } catch (e: Exception) { null }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Engine.log("无障碍兼容通道已连接")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        if (RootCommand.channel == RootCommand.CH_ACCESS) {
            RootCommand.channel = RootCommand.CH_NONE
            Engine.log("无障碍兼容通道已断开")
        }
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
