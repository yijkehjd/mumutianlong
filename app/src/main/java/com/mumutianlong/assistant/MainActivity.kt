package com.mumutianlong.assistant

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.*

class MainActivity : Activity() {
    private val tasks = listOf("每日任务","帮会任务","夺宝马贼","珍珑棋局","燕子坞","四绝庄","老三环","科举考试","英雄试炼","江湖历练","武林悬赏令","缥缈峰","英雄四绝庄")
    private val prefs by lazy { getSharedPreferences("assistant_state", Context.MODE_PRIVATE) }
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            if (::status.isInitialized) status.text = "运行：${if (prefs.getBoolean("running",false)) "运行中" else "已停止"}\n${prefs.getString("last_status","等待启动")}\n最近副本完成：${prefs.getString("last_completion","尚无记录")}"
            handler.postDelayed(this,1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(22,18,22,18) }
        root.addView(TextView(this).apply { text="天龙八部手游 · 自动任务助手 1.1.0"; textSize=22f })
        status = TextView(this).apply { textSize=15f; setPadding(10,12,10,12) }
        root.addView(status, match())
        root.addView(TextView(this).apply { text="自动任务"; textSize=18f })
        tasks.forEach { task -> root.addView(CheckBox(this).apply {
            text=task; isChecked=prefs.getBoolean("task_$task",true)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("task_$task",checked).apply() }
        }) }
        root.addView(Button(this).apply { text="AI 视觉识别设置"; setOnClickListener { showAiSettings() } },match())
        root.addView(Button(this).apply { text="打开无障碍设置"; setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } },match())
        root.addView(Button(this).apply { text="开始"; setOnClickListener {
            if (!isAccessibilityEnabled()) Toast.makeText(this@MainActivity,"请先启用无障碍服务",Toast.LENGTH_LONG).show()
            else { prefs.edit().putBoolean("running",true).putString("last_status","启动成功，等待游戏画面").apply() }
        } },match())
        root.addView(Button(this).apply { text="停止"; setOnClickListener { prefs.edit().putBoolean("running",false).putString("last_status","用户停止").apply() } },match())
        root.addView(TextView(this).apply { text="\n副本完成判断：需要连续两帧识别到明确通关文案才记录完成，不会因画面静止直接判定。AI视觉开启后可辅助判断场景和完成状态。"; textSize=13f })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,12,24,8) }
        val endpoint = EditText(this).apply { hint="OpenAI兼容接口 URL"; setText(prefs.getString("ai_endpoint","https://api.openai.com/v1/chat/completions")) }
        val model = EditText(this).apply { hint="视觉模型名称"; setText(prefs.getString("ai_model","gpt-4o-mini")) }
        val key = EditText(this).apply { hint="API Key（留空则保留已保存密钥）"; inputType=129 }
        val enabled = CheckBox(this).apply { text="启用 AI 视觉分析（截图将发送到所配置的服务商）"; isChecked=prefs.getBoolean("ai_enabled",false) }
        box.addView(TextView(this).apply { text="兼容 OpenAI Chat Completions + image_url 的视觉模型接口。仅支持 HTTPS。API Key 使用 Android Keystore 加密保存。调用可能产生服务商费用。" })
        box.addView(endpoint); box.addView(model); box.addView(key); box.addView(enabled)
        AlertDialog.Builder(this).setTitle("AI API 配置").setView(box)
            .setPositiveButton("保存") { _, _ ->
                val url=endpoint.text.toString().trim()
                if (!url.startsWith("https://")) { Toast.makeText(this,"接口必须使用 HTTPS",Toast.LENGTH_LONG).show(); return@setPositiveButton }
                prefs.edit().putString("ai_endpoint",url).putString("ai_model",model.text.toString().trim()).putBoolean("ai_enabled",enabled.isChecked).apply()
                if (key.text.isNotBlank()) AiKeyStore(this).save(key.text.toString())
                Toast.makeText(this,"AI 配置已保存",Toast.LENGTH_SHORT).show()
            }.setNegativeButton("取消",null).show()
    }

    private fun match()=ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun isAccessibilityEnabled():Boolean {
        val m=getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        return m.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            it.resolveInfo.serviceInfo.packageName==packageName && it.resolveInfo.serviceInfo.name.endsWith("GameAccessibilityService")
        }
    }
    override fun onResume(){ super.onResume(); handler.post(refresh) }
    override fun onPause(){ handler.removeCallbacks(refresh); super.onPause() }
}
