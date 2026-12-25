package com.mumutianlong.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var badge: TextView
    private lateinit var statusText: TextView
    private lateinit var diagText: TextView
    private lateinit var channelText: TextView
    private lateinit var logView: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var dotRoot: View
    private lateinit var dotCapture: View
    private lateinit var dotOcr: View
    private lateinit var dotInject: View
    private lateinit var txtRoot: TextView
    private lateinit var txtCapture: TextView
    private lateinit var txtOcr: TextView
    private lateinit var txtInject: TextView
    private lateinit var taskContainer: LinearLayout
    private lateinit var taskCount: TextView
    private lateinit var btnScript: android.widget.Button

    private val checks = ArrayList<CheckBox>()
    private val prefs by lazy { getSharedPreferences("assistant_state", MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())

    private val refresher = object : Runnable {
        override fun run() {
            statusText.text = "${Engine.status}  |  ${Engine.lastAction.ifBlank { "尚无动作" }}"
            diagText.text = Engine.diagMessage
            channelText.text = "${Engine.scene} · ${Phase.from(Engine.phase).label} · 注入 ${RootCommand.channel} / 截图 ${RootCommand.shotChannel}"
            badge.text = when {
                Engine.running -> "● 运行中"
                Engine.diagInject == 2 -> "● 环境异常"
                else -> "● 未启动"
            }
            badge.setTextColor(
                when {
                    Engine.running -> getColor(R.color.green)
                    Engine.diagInject == 2 -> getColor(R.color.red)
                    else -> getColor(R.color.cyan)
                }
            )
            lamp(dotRoot, txtRoot, Engine.diagRoot, "正常", "不可用",
                if (RootCommand.channel == RootCommand.CH_ACCESS) "兼容通道" else null)
            lamp(dotCapture, txtCapture, Engine.diagCapture,
                if (RootCommand.shotChannel == RootCommand.SHOT_ACCESS) "无障碍截图" else "ROOT截图", "失败")
            lamp(dotOcr, txtOcr, Engine.diagOcr, "正常", "失败")
            lamp(dotInject, txtInject, Engine.diagInject, "已验证", "失败")
            handler.postDelayed(this, 800)
        }
    }

    private fun lamp(dot: View, label: TextView, state: Int, ok: String, bad: String, warn: String? = null) {
        when (state) {
            1 -> { dot.setBackgroundResource(R.drawable.dot_ok); label.text = ok; label.setTextColor(getColor(R.color.green)) }
            2 -> {
                if (warn != null) { dot.setBackgroundResource(R.drawable.dot_warn); label.text = warn; label.setTextColor(getColor(R.color.gold)) }
                else { dot.setBackgroundResource(R.drawable.dot_bad); label.text = bad; label.setTextColor(getColor(R.color.red)) }
            }
            else -> { dot.setBackgroundResource(R.drawable.dot_idle); label.text = "未检测"; label.setTextColor(getColor(R.color.dim)) }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Engine.attach(filesDir)
        setContentView(R.layout.activity_main)

        badge = findViewById(R.id.badge)
        statusText = findViewById(R.id.statusText)
        diagText = findViewById(R.id.diagText)
        channelText = findViewById(R.id.channelText)
        logView = findViewById(R.id.logView)
        logScroll = findViewById(R.id.logScroll)
        dotRoot = findViewById(R.id.dotRoot)
        dotCapture = findViewById(R.id.dotCapture)
        dotOcr = findViewById(R.id.dotOcr)
        dotInject = findViewById(R.id.dotInject)
        txtRoot = findViewById(R.id.txtRoot)
        txtCapture = findViewById(R.id.txtCapture)
        txtOcr = findViewById(R.id.txtOcr)
        txtInject = findViewById(R.id.txtInject)
        taskContainer = findViewById(R.id.taskContainer)
        taskCount = findViewById(R.id.taskCount)
        btnScript = findViewById(R.id.btnScript)
        updateScriptButton()

        findViewById<View>(R.id.btnScript).setOnClickListener {
            val next = !scriptOn()
            prefs.edit().putBoolean(TaskFlows.PREF_SCRIPT, next).apply()
            updateScriptButton()
            Engine.log("坐标脚本兜底已${if (next) "开启" else "关闭"}（下次「开始」生效）")
        }
        findViewById<View>(R.id.btnStart).setOnClickListener {
            Engine.log("点击「开始」")
            RunnerService.start(this)
            Engine.log("前台服务已请求启动；切回游戏画面即可")
        }
        findViewById<View>(R.id.btnStop).setOnClickListener {
            Engine.log("点击「停止」")
            RunnerService.stop(this)
        }
        findViewById<View>(R.id.btnDiag).setOnClickListener { autoDiagnose() }
        findViewById<View>(R.id.btnTap).setOnClickListener {
            Engine.log("3 秒后注入一次屏幕中心点击 (640,360)，请立刻切回游戏观察触摸反馈")
            Thread {
                Thread.sleep(3000)
                try {
                    val v = RootCommand.verifyTap(640, 360)
                    Engine.log("测试点击结果：$v")
                } catch (e: Exception) { Engine.log("测试点击失败：${e.message}") }
            }.start()
        }
        findViewById<View>(R.id.btnCompat).setOnClickListener {
            Engine.log("打开无障碍设置：请找到「天龙任务助手 · 兼容通道」并开启")
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (e: Exception) { Engine.log("无法打开无障碍设置：${e.message}") }
        }
        findViewById<View>(R.id.btnAi).setOnClickListener { showAiSettings() }
        findViewById<View>(R.id.btnShot).setOnClickListener {
            Engine.log("手动切换截图通道（注入通道保持不变）")
            Thread {
                val r = RootCommand.switchShotChannel()
                Engine.log("切换截图通道结果：$r")
                if (r.startsWith("无法切换")) {
                    Engine.log("建议：点「兼容模式」开启无障碍服务后再切，或重新自检")
                } else {
                    try {
                        val b = RootCommand.capture()
                        val st = RootCommand.stats(b)
                        Engine.log("新通道实测：${b.width}x${b.height} ${st.summary()}；" +
                            "保存 ${RootCommand.saveCapture(b, filesDir, "switch_capture.png")}")
                        b.recycle()
                    } catch (e: Exception) { Engine.log("新通道实测失败：${e.message}") }
                }
            }.start()
        }
        findViewById<View>(R.id.btnClear).setOnClickListener { Engine.clear(); refreshLog() }
        findViewById<View>(R.id.btnAll).setOnClickListener { setAll(true) }
        findViewById<View>(R.id.btnNone).setOnClickListener { setAll(false) }
        findViewById<View>(R.id.btnSkip).setOnClickListener {
            if (!Engine.running) {
                Engine.log("当前未运行，无需跳过")
            } else {
                Engine.log("点击「跳过当前」：立即结束当前任务，进入下一项")
                RunnerService.skipCurrent(this)
            }
        }

        buildTaskList()
        autoDiagnose()
    }

    private fun scriptOn(): Boolean = prefs.getBoolean(TaskFlows.PREF_SCRIPT, true)

    private fun updateScriptButton() {
        val on = scriptOn()
        btnScript.text = if (on) "脚本兜底 开" else "脚本兜底 关"
        btnScript.setTextColor(getColor(if (on) R.color.accent else R.color.dim))
    }

    private fun autoDiagnose() {
        Thread { Diagnostics.run(filesDir) { line -> Engine.log(line) } }.start()
    }

    private fun kindLabel(kind: String): String = when (kind) {
        TaskFlows.K_DAILY -> "每日10环"
        TaskFlows.K_XUANSHANG -> "至尊循环"
        TaskFlows.K_DIRECT -> "首领"
        TaskFlows.K_FIELD -> "场景"
        else -> "副本"
    }

    private fun buildTaskList() {
        // First launch = all selected. Afterwards an EMPTY set really means
        // "user unchecked everything", so it must never fall back to all.
        val initialized = prefs.getBoolean(TaskFlows.PREF_TASKS_INIT, false)
        val saved: Set<String> = if (initialized)
            prefs.getStringSet(TaskFlows.PREF_TASKS, null) ?: emptySet()
        else {
            val all = TaskFlows.ALL.map { it.name }.toSet()
            prefs.edit().putBoolean(TaskFlows.PREF_TASKS_INIT, true)
                .putStringSet(TaskFlows.PREF_TASKS, all).apply()
            all
        }
        var lastGroup = ""
        var row: LinearLayout? = null
        var col = 0
        fun newRow(): LinearLayout {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            taskContainer.addView(r)
            return r
        }
        for (t in TaskFlows.ALL) {
            if (t.group != lastGroup) {
                lastGroup = t.group
                row = null; col = 0
                val header = TextView(this).apply {
                    text = "— $lastGroup —"
                    textSize = 10f
                    setTextColor(getColor(R.color.cyan))
                    setPadding(0, dp(3), 0, 0)
                }
                taskContainer.addView(header)
            }
            if (col == 0) row = newRow()
            val cb = CheckBox(this).apply {
                text = "${t.name}  ×${t.limit}  [${kindLabel(t.kind)}]"
                textSize = 11f
                setTextColor(getColor(R.color.text))
                buttonTintList = ColorStateList.valueOf(getColor(R.color.accent))
                isChecked = saved.contains(t.name)
                minimumHeight = 0
                setPadding(dp(2), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnCheckedChangeListener { _, _ -> saveChecks() }
            }
            row!!.addView(cb)
            checks.add(cb)
            col = (col + 1) % 2
        }
        updateCount()
    }

    private fun setAll(on: Boolean) {
        for (cb in checks) cb.isChecked = on
        saveChecks()
        Engine.log("任务勾选：${if (on) "全选" else "全不选"}，共 ${checks.count { it.isChecked }} 项")
    }

    private fun updateCount() {
        val n = checks.count { it.isChecked }
        taskCount.text = "已选 $n/${checks.size}"
        taskCount.setTextColor(getColor(if (n == 0) R.color.red else R.color.accent))
    }

    private fun saveChecks() {
        val set = HashSet<String>()
        for (i in checks.indices) if (checks[i].isChecked) set.add(TaskFlows.ALL[i].name)
        prefs.edit()
            .putBoolean(TaskFlows.PREF_TASKS_INIT, true)
            .putStringSet(TaskFlows.PREF_TASKS, set)
            .apply()
        updateCount()
        if (Engine.running) Engine.log("勾选已保存（运行中改动在下次「开始」生效；要立即跳过请点「跳过当前」）")
    }

    private fun showAiSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val endpoint = EditText(this).apply {
            hint = "endpoint"; setText(prefs.getString("ai_endpoint", AiVisionClient.DEFAULT_ENDPOINT))
            textSize = 12f; setTextColor(getColor(R.color.text))
        }
        val model = EditText(this).apply {
            hint = "model"; setText(prefs.getString("ai_model", AiVisionClient.DEFAULT_MODEL))
            textSize = 12f; setTextColor(getColor(R.color.text))
        }
        val key = EditText(this).apply {
            hint = "API Key（留空即清除）"; textSize = 12f
            setTextColor(getColor(R.color.text))
        }
        val enable = CheckBox(this).apply {
            text = "启用 AI 视觉兜底（不填 Key 则纯离线）"
            textSize = 11f
            setTextColor(getColor(R.color.text))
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
