package com.mumutianlong.assistant

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private val checks = ArrayList<CheckBox>()
    private val prefs by lazy { getSharedPreferences("assistant_state", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            statusView.text = "状态：${Engine.status}\n最近动作：${Engine.lastAction.ifBlank { "无" }}\n最近识别：${Engine.lastOcr.take(90).ifBlank { "无" }}"
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.attach(filesDir)

        val root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(8), dp(8))
        }
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#11151F"))
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        root.addView(left, LinearLayout.LayoutParams(dp(390), ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val title = TextView(this).apply {
            text = "天龙任务助手 v3.0 · root 直驱"
            textSize = 17f; setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1B2436"))
        }
        left.addView(title)

        statusView = TextView(this).apply {
            text = "状态：未启动"
            textSize = 12f
            setTextColor(Color.parseColor("#33415C"))
            setPadding(0, dp(4), 0, dp(6))
        }
        left.addView(statusView)

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(button("开始") {
            Engine.log("点击「开始」")
            RunnerService.start(this@MainActivity)
            Engine.log("已请求启动前台服务，请切回游戏画面")
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(button("停止") {
            Engine.log("点击「停止」")
            RunnerService.stop(this@MainActivity)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(button("环境自检") {
            Thread { Diagnostics.run { line -> Engine.log(line) } }.start()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        left.addView(row1, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(button("测试点击") {
            Thread {
                try {
                    val r = RootCommand.tap(640, 360)
                    Engine.log("测试点击 (640,360)：$r —— 请观察游戏内是否有触摸反馈")
                } catch (e: Exception) { Engine.log("测试点击失败：${e.message}") }
            }.start()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(button("AI 设置") { showAiSettings() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row2.addView(button("清空日志") { Engine.clear(); refreshLog() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        left.addView(row2, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        left.addView(TextView(this).apply {
            text = "任务队列（取消勾选即跳过）"
            textSize = 13f; setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(2))
        })

        val saved: Set<String> = prefs.getStringSet(TaskFlows.PREF_TASKS, null) ?: emptySet()
        val taskContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var lastGroup = ""
        for (t in TaskFlows.ALL) {
            if (t.group != lastGroup) {
                lastGroup = t.group
                taskContainer.addView(TextView(this).apply {
                    text = "— $lastGroup —"; textSize = 11f
                    setTextColor(Color.parseColor("#7A86A0"))
                    setPadding(0, dp(3), 0, 0)
                })
            }
            val cb = CheckBox(this).apply {
                text = "${t.name}  (每日 ${t.limit} 次)"
                textSize = 12f
                isChecked = saved.isEmpty() || saved.contains(t.name)
                setOnCheckedChangeListener { _, _ -> saveChecks() }
            }
            checks.add(cb)
            taskContainer.addView(cb)
        }
        val taskScroll = ScrollView(this).apply { addView(taskContainer) }
        left.addView(taskScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        left.addView(TextView(this).apply {
            text = "无需无障碍服务 / 无需悬浮窗权限。日志：" + Engine.logFile()?.absolutePath
            textSize = 10f; setTextColor(Color.parseColor("#8A93A8"))
            setPadding(0, dp(4), 0, 0)
        })

        right.addView(TextView(this).apply {
            text = "运行日志（每一步的识别结果与点击坐标）"
            textSize = 12f; setTextColor(Color.parseColor("#8FA6D8"))
        })
        logView = TextView(this).apply {
            text = ""; textSize = 11f
            setTextColor(Color.parseColor("#D7E2F5"))
            typeface = Typeface.MONOSPACE
        }
        logScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#11151F"))
            addView(logView)
        }
        right.addView(logScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun button(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label; textSize = 12f; isAllCaps = false
            setOnClickListener { action() }
        }

    private fun saveChecks() {
        val set = HashSet<String>()
        for (i in checks.indices) if (checks[i].isChecked) set.add(TaskFlows.ALL[i].name)
        prefs.edit().putStringSet(TaskFlows.PREF_TASKS, set).apply()
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val endpoint = EditText(this).apply {
            hint = "endpoint"; setText(prefs.getString("ai_endpoint", AiVisionClient.DEFAULT_ENDPOINT))
            textSize = 12f
        }
        val model = EditText(this).apply {
            hint = "model"; setText(prefs.getString("ai_model", AiVisionClient.DEFAULT_MODEL))
            textSize = 12f
        }
        val key = EditText(this).apply {
            hint = "API Key（留空即清除）"; textSize = 12f
        }
        val enable = CheckBox(this).apply {
            text = "启用 AI 视觉兜底（不填 Key 则纯离线）"
            isChecked = prefs.getBoolean("ai_enabled", false)
        }
        box.addView(endpoint); box.addView(model); box.addView(key); box.addView(enable)
        AlertDialog.Builder(this)
            .setTitle("AI 视觉识别设置（可选）")
            .setView(box)
            .setPositiveButton("保存") { _, _ ->
                prefs.edit()
                    .putString("ai_endpoint", endpoint.text.toString().trim())
                    .putString("ai_model", model.text.toString().trim())
                    .putBoolean("ai_enabled", enable.isChecked)
                    .apply()
                AiKeyStore(this).save(key.text.toString().trim())
                Engine.log("AI 设置已保存：启用=${enable.isChecked} model=${model.text}")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun appendLog(line: String) {
        logView.append(line + "\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun refreshLog() {
        logView.text = Engine.snapshot().joinToString("\n")
        if (logView.text.isNotEmpty()) logView.append("\n")
        logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onResume() {
        super.onResume()
        Engine.onLog = { line -> runOnUiThread { appendLog(line) } }
        refreshLog()
        handler.post(refresher)
    }

    override fun onPause() {
        Engine.onLog = null
        handler.removeCallbacks(refresher)
        super.onPause()
    }
}
