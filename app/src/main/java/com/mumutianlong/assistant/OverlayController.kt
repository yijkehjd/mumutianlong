package com.mumutianlong.assistant

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Always-on-top panel: single tap toggles the engine, double tap is the emergency stop. */
class OverlayController(
    private val context: Context,
    private val onToggle: () -> Unit,
    private val onEmergency: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var label: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var shown = false
    private var lastTap = 0L
    private var emergency = false

    fun canShow() = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context)

    fun show() {
        if (shown || !canShow()) return
        val text = TextView(context).apply {
            text = "天龙助手｜已停止\n单击开始 / 双击急停"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(14, 10, 14, 10)
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(205, 24, 30, 44))
            addView(text)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 96 }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        panel.setOnTouchListener { _, event ->
            val p = lp ?: return@setOnTouchListener true
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = p.x; startY = p.y; touchX = event.rawX; touchY = event.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > 8 || abs(dy) > 8) moved = true
                    p.x = startX + dx.toInt(); p.y = startY + dy.toInt()
                    try { root?.let { wm.updateViewLayout(it, p) } } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTap < 420) { emergency = true; paint(); onEmergency() }
                        else onToggle()
                        lastTap = now
                    }
                    true
                }
                else -> false
            }
        }
        try {
            wm.addView(panel, params)
            root = panel; label = text; lp = params; shown = true
        } catch (_: Exception) {}
    }

    fun update(status: String) {
        label?.post { if (!emergency) label?.text = status }
    }

    fun setEmergency(value: Boolean) { emergency = value; paint() }

    private fun paint() {
        root?.post {
            root?.setBackgroundColor(
                if (emergency) Color.argb(225, 176, 42, 42) else Color.argb(205, 24, 30, 44)
            )
            if (emergency) label?.text = "已急停｜单击恢复"
        }
    }

    fun hide() {
        try { root?.let { wm.removeView(it) } } catch (_: Exception) {}
        root = null; label = null; lp = null; shown = false
    }
}
