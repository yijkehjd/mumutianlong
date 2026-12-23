package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.*

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("assistant_state", Context.MODE_PRIVATE) }
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            if (::status.isInitialized) status.text = statusText()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 18)
        }
        root.addView(TextView(this).apply {
            text = "天龙八部手游 · 自动任务助手 2.0.0"
            textSize = 22f
        })
        status = TextView(this).apply { textSize = 14f; setPadding(10, 12, 10, 12) }
        root.addView(status, match())

        root.addView(TextView(this).apply { text = "自动任务（按 每日任务 → 夺宝马贼 → 每日副本 顺序执行）"; textSize = 16f })
        var lastGroup: TaskGroup? = null
        TaskFlows.ALL.forEach { task ->
            if (task.group != lastGroup) {
                root.addView(TextView(this).apply {
                    text = "— ${task.group.label} —"
                    textSize = 15f
                    setPadding(0, 8, 0, 0)
                })
                lastGroup = task.group
            }
            root.addView(CheckBox(this).apply {
                text = task.name
                isChecked = prefs.getBoolean("task_${task.name}", true)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean("task_${task.name}", checked).apply()
                }
            })
        }

        root.addView(Button(this).apply {
            text = "悬浮窗权限（开始/停止/急停）"
            setOnClickListener {
                if (Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "悬浮窗权限已授予", Toast.LENGTH_SHORT).show()
                } else {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                }
            }
        }, match())
        root.addView(Button(this).apply {
            text = "AI 视觉识别设置（智谱 GLM-4V-Flash 免费）"
            setOnClickListener { showAiSettings() }
        }, match())
        root.addView(Button(this).apply {
            text = "打开无障碍设置"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, match())
        root.addView(Button(this).apply {
            text = "开始"
            setOnClickListener {
                if (!isAccessibilityEnabled()) {
                    Toast.makeText(this@MainActivity, "请先启用无障碍服务", Toast.LENGTH_LONG).show()
                } else {
                    prefs.edit().putBoolean("running", true)
                        .putString("last_status", "启动成功，等待游戏画面").apply()
                }
            }
        }, match())
        root.addView(Button(this).apply {
            text = "停止"
            setOnClickListener {
                prefs.edit().putBoolean("running", false)
                    .putString("last_status", "用户停止").apply()
            }
        }, match())
        root.addView(TextView(this).apply {
            text = "\n运行方式：悬浮窗单击开始/停止，双击或连按两次音量下急停。\n" +
                "混合识别：本地中文 OCR + 关键词/同行按钮关联为主，未知画面才调用免费视觉模型兜底。\n" +
                "战斗完全依赖游戏自带自动战斗；连续两帧确认通关才计入次数。\n" +
                "已 root：系统截图失败时用 su screencap 兜底，可绕过 FLAG_SECURE。"
            textSize = 13f
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun statusText(): String {
        val running = prefs.getBoolean("running", false)
        val ai = if (prefs.getBoolean("ai_enabled", false)) "已开启" else "未开启（纯本地规则）"
        return "运行：${if (running) "运行中" else "已停止"}\n" +
            "${prefs.getString("last_status", "等待启动")}\n" +
            "最近完成：${prefs.getString("last_completion", "尚无记录")}\n" +
            "无障碍：${if (isAccessibilityEnabled()) "已启用" else "未启用"}　" +
            "悬浮窗：${if (Settings.canDrawOverlays(this)) "已授权" else "未授权"}\n" +
            "AI 兜底：$ai"
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 12, 24, 8)
        }
        val endpoint = EditText(this).apply {
            hint = "OpenAI 兼容接口 URL"
            setText(prefs.getString("ai_endpoint", AiVisionClient.DEFAULT_ENDPOINT))
        }
        val model = EditText(this).apply {
            hint = "视觉模型名称"
            setText(prefs.getString("ai_model", AiVisionClient.DEFAULT_MODEL))
        }
        val key = EditText(this).apply {
            hint = "API Key（留空则保留已保存密钥）"
            inputType = 129
        }
        val enabled = CheckBox(this).apply {
            text = "启用 AI 视觉兜底（截图将发送到所配置的服务商）"
            isChecked = prefs.getBoolean("ai_enabled", false)
        }
        box.addView(TextView(this).apply {
            text = "默认使用智谱 GLM-4V-Flash：官方标注为完全免费的图像理解模型，有速率限制。" +
                "不填 Key 或不开启时，全部走本地 OCR，零费用零联网。API Key 用 Android Keystore 加密保存。"
            textSize = 13f
        })
        box.addView(endpoint); box.addView(model); box.addView(key); box.addView(enabled)
        AlertDialog.Builder(this).setTitle("AI API 配置").setView(box)
            .setPositiveButton("保存") { _, _ ->
                val url = endpoint.text.toString().trim()
                if (!url.startsWith("https://")) {
                    Toast.makeText(this, "接口必须使用 HTTPS", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                prefs.edit().putString("ai_endpoint", url)
                    .putString("ai_model", model.text.toString().trim())
                    .putBoolean("ai_enabled", enabled.isChecked).apply()
                if (key.text.isNotBlank()) AiKeyStore(this).save(key.text.toString())
                Toast.makeText(this, "AI 配置已保存", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null).show()
    }

    private fun match() = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun isAccessibilityEnabled(): Boolean {
        val m = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        return m.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            it.resolveInfo.serviceInfo.packageName == packageName &&
                it.resolveInfo.serviceInfo.name.endsWith("GameAccessibilityService")
        }
    }

    override fun onResume() { super.onResume(); handler.post(refresh) }
    override fun onPause() { handler.removeCallbacks(refresh); super.onPause() }
}
