package com.mumutianlong.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private val taskNames = listOf("每日任务", "马贼", "每日副本", "珍珑棋局", "燕子坞", "四绝庄", "老三环", "科举任务", "帮会任务", "其他活动")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(28, 24, 28, 24)
        }
        root.addView(TextView(this).apply { text = "天龙八部手游 · 自动任务助手"; textSize = 22f })
        root.addView(TextView(this).apply { text = "MuMu / Android 12 / 1280×720\n当前版本：0.1.0（自动化框架预览）"; textSize = 14f; setPadding(0, 12, 0, 18) })
        root.addView(TextView(this).apply { text = "选择要执行的任务"; textSize = 18f })
        taskNames.forEach { name ->
            root.addView(CheckBox(this).apply {
                text = name
                isChecked = getPreferences(0).getBoolean(name, true)
                setOnCheckedChangeListener { _, checked -> getPreferences(0).edit().putBoolean(name, checked).apply() }
            })
        }
        root.addView(Button(this).apply {
            text = "开启无障碍服务设置"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(Button(this).apply {
            text = "开始任务（需完成界面规则配置）"
            setOnClickListener {
                getPreferences(0).edit().putBoolean("running", true).apply()
                android.widget.Toast.makeText(this@MainActivity, "已记录启动请求。当前版本尚未配置游戏界面识别规则，不会盲目点击。", android.widget.Toast.LENGTH_LONG).show()
            }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(Button(this).apply {
            text = "停止任务"
            setOnClickListener {
                getPreferences(0).edit().putBoolean("running", false).apply()
                android.widget.Toast.makeText(this@MainActivity, "已停止任务请求", android.widget.Toast.LENGTH_SHORT).show()
            }
        }, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(TextView(this).apply {
            text = "\n下一步：导入游戏截图，逐个配置任务入口、完成状态和安全停止条件。\n注意：请勿在游戏更新后直接沿用旧坐标。"
            textSize = 13f
        })
        setContentView(root)
    }
}
