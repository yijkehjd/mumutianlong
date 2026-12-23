package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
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
        "每日任务", "夺宝马贼", "燕子坞", "四绝庄", "老三环",
        "珍珑棋局", "科举考试", "帮会任务", "英雄试炼", "江湖历练",
        "武林悬赏令", "缥缈峰", "英雄四绝庄"
    )
    private val prefs by lazy { getSharedPreferences("assistant_state", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
        }
        content.addView(TextView(this).apply {
            text = "天龙八部手游 · 自动任务助手"
            textSize = 23f
        })
        content.addView(TextView(this).apply {
            text = "MuMu / Android 12 / 1280×720\n版本 0.2.0 · 无障碍文字节点点击模式"
            textSize = 14f
            setPadding(0, 8, 0, 16)
        })
        content.addView(TextView(this).apply {
            text = "选择需要自动点击的任务（仅在游戏界面出现对应文字且节点可点击时操作）"
            textSize = 16f
        })
        tasks.forEach { task ->
            content.addView(CheckBox(this).apply {
                text = task
                isChecked = prefs.getBoolean("task_$task", true)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean("task_$task", checked).apply()
                }
            })
        }
        content.addView(Button(this).apply {
            text = "打开无障碍设置"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, matchWidth())
        content.addView(Button(this).apply {
            text = "开始自动任务"
            setOnClickListener {
                if (!isAccessibilityEnabled()) {
                    Toast.makeText(this@MainActivity, "请先在无障碍设置中启用“天龙任务助手”", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putBoolean("running", true).apply()
                    Toast.makeText(this@MainActivity, "已启动。切回游戏后会尝试点击可访问的任务文字。", Toast.LENGTH_LONG).show()
                }
            }
        }, matchWidth())
        content.addView(Button(this).apply {
            text = "停止自动任务"
            setOnClickListener {
                prefs.edit().putBoolean("running", false).apply()
                Toast.makeText(this@MainActivity, "自动任务已停止", Toast.LENGTH_SHORT).show()
            }
        }, matchWidth())
        content.addView(TextView(this).apply {
            text = "\n工作方式：监听当前界面的无障碍文字节点，识别已勾选的任务名称，并点击对应任务行；每次点击后等待界面变化，避免连续误点。\n\n重要限制：如果游戏把界面绘制成不可访问的纯图片/画布，无障碍服务读不到任务文字，本版本不会猜坐标或盲目点击。当前版本先实现“识别到任务文字后点击任务行”，尚未实现自动战斗、组队和奖励领取。"
            textSize = 13f
        })
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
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
