package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val tasks = listOf(
        "每日任务", "帮会任务", "夺宝马贼", "珍珑棋局", "燕子坞", "四绝庄",
        "老三环", "科举考试", "英雄试炼", "江湖历练", "武林悬赏令",
        "缥缈峰", "英雄四绝庄"
    )
    private val prefs by lazy { getSharedPreferences("assistant_state", Context.MODE_PRIVATE) }
    private lateinit var statusView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            if (::statusView.isInitialized) {
                val running = prefs.getBoolean("running", false)
                statusView.text = "运行状态：${if (running) "运行中" else "已停止"}\n识别状态：${prefs.getString("last_status", "等待启动")}"
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
        }
        root.addView(TextView(this).apply {
            text = "天龙八部手游 · 自动任务助手"
            textSize = 23f
        })
        root.addView(TextView(this).apply {
            text = "正式版 1.0.0 · MuMu / Android 12 / 横屏 1280×720\n中文屏幕 OCR + 无障碍节点识别 + 手势点击"
            textSize = 14f
            setPadding(0, 8, 0, 14)
        })
        statusView = TextView(this).apply {
            textSize = 15f
            setPadding(12, 12, 12, 12)
            text = "运行状态：已停止"
        }
        root.addView(statusView, matchWidth())
        root.addView(TextView(this).apply {
            text = "任务选择（默认全部启用）"
            textSize = 17f
            setPadding(0, 14, 0, 4)
        })
        tasks.forEach { task ->
            root.addView(CheckBox(this).apply {
                text = task
                isChecked = prefs.getBoolean("task_$task", true)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean("task_$task", checked).apply()
                }
            })
        }
        root.addView(Button(this).apply {
            text = "打开无障碍设置"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "开始自动任务"
            setOnClickListener {
                if (!isAccessibilityEnabled()) {
                    Toast.makeText(this@MainActivity, "请先启用“天龙任务助手”无障碍服务", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putBoolean("running", true).putString("last_status", "已启动，等待游戏界面").apply()
                    Toast.makeText(this@MainActivity, "已启动，请切换到游戏活动界面", Toast.LENGTH_LONG).show()
                }
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "暂停 / 停止"
            setOnClickListener {
                prefs.edit().putBoolean("running", false).putString("last_status", "用户已停止").apply()
                Toast.makeText(this@MainActivity, "自动任务已停止", Toast.LENGTH_SHORT).show()
            }
        }, matchWidth())
        root.addView(TextView(this).apply {
            text = "\n操作说明\n1. 安装后启用无障碍服务。\n2. 打开游戏并进入活动列表。\n3. 回到助手选择任务并启动，再切回游戏。\n4. 助手通过中文 OCR 查找任务名称及同行的“参加/前往”按钮，识别不到时不会猜坐标。\n\n安全边界\n本版本完成屏幕 OCR、任务入口定位、可见文字点击、状态日志和停止控制。未知弹窗、组队确认、战斗技能、通关判断和领奖尚未形成可靠规则时不会自动乱点。首次运行请在模拟器内观察点击结果。"
            textSize = 13f
            setPadding(0, 14, 0, 12)
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun matchWidth() = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun isAccessibilityEnabled(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == packageName &&
                it.resolveInfo.serviceInfo.name.endsWith("GameAccessibilityService") }
    }
}
