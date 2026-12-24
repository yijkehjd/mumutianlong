package com.mumutianlong.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** Foreground loop: screenshot -> OCR -> decide -> root input tap -> wait. */
class RunnerService : Service() {

    companion object {
        const val ACTION_STOP = "com.mumutianlong.assistant.STOP"
        fun start(ctx: Context) {
            val i = Intent(ctx, RunnerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RunnerService::class.java).setAction(ACTION_STOP))
        }
    }

    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Engine.attach(filesDir)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("runner", "任务运行", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Engine.log("收到停止指令")
            Engine.running = false
            Engine.status = "正在停止"
            return START_NOT_STICKY
        }
        if (Engine.running) return START_STICKY
        val notification: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, "runner")
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }.setContentTitle("天龙任务助手")
            .setContentText("任务引擎运行中")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(1, notification)
        Engine.running = true
        Engine.taskIndex = 0
        Engine.status = "运行中"
        worker = Thread { loop() }.apply { isDaemon = true; start() }
        return START_STICKY
    }

    private fun loadEnabled(): List<TaskFlows.Task> {
        val prefs = getSharedPreferences("assistant_state", Context.MODE_PRIVATE)
        val set = prefs.getStringSet(TaskFlows.PREF_TASKS, null) ?: return TaskFlows.ALL
        val out = ArrayList<TaskFlows.Task>()
        for (t in TaskFlows.ALL) if (set.contains(t.name)) out.add(t)
        // Compatibility with task lists saved by older versions.
        return if (out.isEmpty()) TaskFlows.ALL else out
    }

    private fun loop() {
        val ocr = OcrEngine()
        val ai = AiVisionClient(this)
        var stall = 0
        var lastClickAt = 0L
        var lastAiAt = 0L
        var lastDoneAt = 0L
        var lastTap = ""
        var blankFrames = 0
        var sameSignatureFrames = 0
        var lastSignature = 0L
        var lastCountLine = ""
        var fieldSince = 0L
        val done = HashMap<String, Int>()
        try {
            Engine.log("=== 引擎启动 ===")
            try {
                val ch = RootCommand.ensureChannel()
                Engine.log("操作通道：$ch")
            } catch (e: Exception) {
                Engine.log("!! 无可用操作通道：${e.message}；请开启兼容模式或 MuMu 的 Root 权限")
                throw e
            }
            val probe = RootCommand.capture()
            Engine.log("截图通道通过：${probe.width}x${probe.height}（${RootCommand.shotChannel}）${RootCommand.stats(probe).summary()}")
            probe.recycle()
            val enabled = loadEnabled()
            Engine.log("已启用 ${enabled.size} 项任务：" + enabled.joinToString("、") { it.name })

            while (Engine.running) {
                val bitmap = RootCommand.capture()
                val w = bitmap.width
                val h = bitmap.height
                val lines = ocr.read(bitmap)
                val summary = lines.take(16).joinToString(" | ") { it.text }
                Engine.lastOcr = summary
                val scene = Brain.scene(lines, w, h)
                Engine.scene = scene
                val fs = RootCommand.stats(bitmap)
                if (fs.signature == lastSignature) sameSignatureFrames++ else sameSignatureFrames = 0
                lastSignature = fs.signature
                if (lines.isEmpty()) {
                    Engine.log("本帧 OCR 无文字；${fs.summary()}；截图通道 ${RootCommand.shotChannel}")
                    if (fs.blank || sameSignatureFrames >= 4) {
                        blankFrames++
                        Engine.log("!! 画面疑似空白/冻结（连续 $blankFrames 帧，签名重复 $sameSignatureFrames 帧）")
                        if (blankFrames >= 3) {
                            val r = RootCommand.switchShotChannel(RootCommand.SHOT_ACCESS)
                            Engine.log("尝试切换截图通道：$r（注入通道不受影响）")
                            blankFrames = 0
                            sameSignatureFrames = 0
                        }
                    } else {
                        blankFrames = 0
                        Engine.log("画面有内容但 OCR 无文字：可能是纯图形/艺术字界面，或需校准词表")
                    }
                } else {
                    blankFrames = 0
                    Engine.log("OCR ${lines.size} 行 [场景:$scene]：$summary")
                    val countLine = lines.filter {
                        TaskFlows.containsAny(it.text, TaskFlows.COUNT_WORDS)
                    }.take(8).joinToString(" | ") { it.text }
                    if (countLine.isNotEmpty() && countLine != lastCountLine) {
                        lastCountLine = countLine
                        Engine.log("状态文案：$countLine")
                    }
                }

                val idx = Engine.taskIndex
                val task: TaskFlows.Task? = if (idx < enabled.size) enabled[idx] else null
                Engine.status = if (task != null) "运行中：${task.name} (${idx + 1}/${enabled.size}) [$scene]" else "运行中：收尾 [$scene]"
                val decision = Brain.decide(lines, w, h, task)

                if (decision != null && decision.wait && decision.x == 0) {
                    // Game is auto-pathing / auto-fighting: never tap, never call the AI fallback.
                    stall = 0
                    Engine.log("等待：${decision.reason}")
                } else if (decision != null && decision.x > 0 && decision.y > 0) {
                    stall = 0
                    val now = SystemClock.elapsedRealtime()
                    val key = "${decision.label}@${decision.x},${decision.y}"
                    if (now - lastClickAt >= TaskFlows.CLICK_INTERVAL_MS && key != lastTap) {
                        val jx = (Random.nextInt(-4, 5))
                        val jy = (Random.nextInt(-4, 5))
                        val x = (decision.x + jx).coerceIn(6, w - 6)
                        val y = (decision.y + jy).coerceIn(6, h - 6)
                        val r = RootCommand.tap(x, y)
                        lastClickAt = now
                        lastTap = key
                        Engine.lastAction = "点击(${x},${y}) ${decision.label} / ${decision.reason} / $r"
                        Engine.log("→ ${Engine.lastAction}")
                    } else {
                        Engine.log("节流中，暂不点击：${decision.label}")
                    }
                    if (decision.completed && task != null &&
                        SystemClock.elapsedRealtime() - lastDoneAt >= 6000L
                    ) {
                        lastDoneAt = SystemClock.elapsedRealtime()
                        val n = (done[task.name] ?: 0) + 1
                        done[task.name] = n
                        Engine.log("任务「${task.name}」判定完成 $n/${task.limit}（依据：${decision.reason}）")
                        if (n >= task.limit) {
                            Engine.taskIndex = idx + 1
                            Engine.log("→ 进入下一项：${if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成"}")
                        }
                    }
                } else {
                    if (decision != null && decision.completed && task != null &&
                        SystemClock.elapsedRealtime() - lastDoneAt >= 6000L
                    ) {
                        lastDoneAt = SystemClock.elapsedRealtime()
                        val n = (done[task.name] ?: 0) + 1
                        done[task.name] = n
                        Engine.log("任务「${task.name}」判定完成 $n/${task.limit}（无可点按钮）")
                        if (n >= task.limit) Engine.taskIndex = idx + 1
                    } else {
                        stall++
                        Engine.log("无可点击目标（连续 $stall 帧）")
                    }
                }

                // Field mode: the game walks itself. After one round, tap the top
                // 「活动」icon to return to the list and start the next attempt.
                if (task != null && task.fieldTimeoutMs > 0L) {
                    val inField = scene == "野外寻路" || scene == "副本战斗" || scene == "异常弹窗"
                    if (inField) {
                        val t = SystemClock.elapsedRealtime()
                        if (fieldSince == 0L) fieldSince = t
                        if (t - fieldSince >= task.fieldTimeoutMs) {
                            val p = UiCalibration.returnActivity(w, h)
                            val r = RootCommand.tap(p.first, p.second)
                            Engine.log("→ 野外一轮结束，返回活动列表(${p.first},${p.second}) $r")
                            fieldSince = 0L
                            val n = (done[task.name] ?: 0) + 1
                            done[task.name] = n
                            Engine.log("任务「${task.name}」完成 $n/${task.limit}（野外一轮超时）")
                            if (n >= task.limit) Engine.taskIndex = idx + 1
                            stall = 0
                        }
                    } else if (scene == "活动列表") {
                        fieldSince = 0L
                    }
                }

                // Stuck on an unknown screen: go back to the activity page.
                if (stall >= TaskFlows.RETURN_AFTER_STALL && scene != "活动列表") {
                    val p = UiCalibration.returnActivity(w, h)
                    val r = RootCommand.tap(p.first, p.second)
                    Engine.log("→ 长时间无目标，返回活动列表(${p.first},${p.second}) $r")
                    stall = 0
                }

                // Optional free vision fallback, only when local rules are stuck.
                val now = SystemClock.elapsedRealtime()
                if (stall >= 3 && ai.available() && ai.throttleOk() &&
                    now - lastAiAt >= TaskFlows.AI_MIN_INTERVAL_MS
                ) {
                    lastAiAt = now
                    val box = AtomicReference<List<Double>?>(null)
                    val latch = CountDownLatch(1)
                    val copy = bitmap.copy(bitmap.config ?: android.graphics.Bitmap.Config.ARGB_8888, false)
                    try {
                        ai.analyze(copy) { result ->
                            val v = result.getOrNull()
                            if (v != null && v.confidence >= 0.7 && v.target != null) box.set(v.target)
                            latch.countDown()
                        }
                        latch.await(10, TimeUnit.SECONDS)
                    } catch (e: Exception) {
                        Engine.log("AI 兜底异常：${e.message}")
                    }
                    copy.recycle()
                    val b = box.get()
                    if (b != null && b.size == 4) {
                        val x = ((b[0] + b[2]) / 2 * w).toInt().coerceIn(6, w - 6)
                        val y = ((b[1] + b[3]) / 2 * h).toInt().coerceIn(6, h - 6)
                        val r = RootCommand.tap(x, y)
                        Engine.log("→ AI 兜底点击(${x},${y}) $r")
                        stall = 0
                    } else {
                        Engine.log("AI 兜底未给出可靠目标，降级为等待")
                    }
                }
                bitmap.recycle()

                if (Engine.taskIndex >= enabled.size && enabled.isNotEmpty()) {
                    Engine.log("=== 全部 ${enabled.size} 项任务已完成，自动停止 ===")
                    Engine.running = false
                    break
                }
                Thread.sleep(TaskFlows.CYCLE_MS)
            }
        } catch (e: Exception) {
            Engine.log("!! 引擎异常停止：${e.javaClass.simpleName} ${e.message}")
            Engine.status = "异常停止：${e.message}"
        } finally {
            ocr.close()
            Engine.running = false
            if (Engine.status.startsWith("运行")) Engine.status = "已停止"
            Engine.log("=== 引擎已停止 ===")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        Engine.running = false
        super.onDestroy()
    }
}
