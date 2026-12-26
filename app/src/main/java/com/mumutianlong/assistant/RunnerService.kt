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
import kotlin.random.Random

/**
 * v7.0 main loop: widget-template recognition + event-driven short polling.
 *
 * Fixed flow (活动 → 日常活动 → find card → long-press slow drag → 参加)
 * lives in FlowEngine and MUST be kept in every future version.
 *
 * No OCR and no fixed 45s blind waits: after each click the next frame is
 * checked in ~200ms, so the tool reacts as soon as a widget appears.
 */
class RunnerService : Service() {

    companion object {
        const val ACTION_STOP = "com.mumutianlong.assistant.STOP"
        const val ACTION_SKIP = "com.mumutianlong.assistant.SKIP"
        fun start(ctx: Context) {
            val i = Intent(ctx, RunnerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RunnerService::class.java).setAction(ACTION_STOP))
        }
        /** Immediately end the current task and advance to the next selected one. */
        fun skipCurrent(ctx: Context) {
            if (!Engine.running) return
            ctx.startService(Intent(ctx, RunnerService::class.java).setAction(ACTION_SKIP))
        }
    }

    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Engine.attach(filesDir)
        StageJournal.attach(filesDir)
        WidgetBank.init(this)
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
        if (intent?.action == ACTION_SKIP) {
            Engine.skipRequested = true
            Engine.log("收到「跳过当前」指令")
            return START_STICKY
        }
        if (Engine.running) return START_STICKY
        Engine.skipRequested = false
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
        val initialized = prefs.getBoolean(TaskFlows.PREF_TASKS_INIT, false)
        if (!initialized) return TaskFlows.ALL
        val set = prefs.getStringSet(TaskFlows.PREF_TASKS, null) ?: return TaskFlows.ALL
        val out = ArrayList<TaskFlows.Task>()
        for (t in TaskFlows.ALL) if (set.contains(t.name)) out.add(t)
        // An empty selection is a valid choice ("skip everything"), never fall back to all.
        return out
    }

    private fun loop() {
        val flow = FlowEngine()
        val enabled = loadEnabled()
        var lastClickAt = 0L
        var lastTapKey = ""
        var lastStatus = ""
        var lastSig = 0L
        try {
            Engine.log("=== 引擎启动（v7.3 · 实机控件模板 + 固定流程 + 自己点按钮 + 点击提速 + 任务勾选/跳过）===")
            Engine.log("固定流程：① 点活动 → ② 日常活动 → ③ 找卡片 → ④ 没有就长按慢拖滚动 → ⑤ 点参加")
            Engine.log("控件模板 ${WidgetBank.count} 张 + 卡片图标 ${WidgetBank.iconCount} 张（1280×720 实机裁切）；OCR 不在主循环")
            try { Engine.log("操作通道：${RootCommand.ensureChannel()}") }
            catch (e: Exception) { Engine.log("!! 无可用操作通道：${e.message}"); throw e }
            val probe = RootCommand.capture()
            Engine.log("截图通道通过：${probe.width}x${probe.height}（${RootCommand.shotChannel}）${RootCommand.stats(probe).summary()}")
            probe.recycle()
            Engine.log("已启用 ${enabled.size}/${TaskFlows.ALL.size} 项任务：" +
                if (enabled.isEmpty()) "（未勾选任何任务，如需运行请先在界面勾选）"
                else enabled.joinToString("、") { "${it.name}[${it.kind}]" })
            Engine.log("未勾选的任务直接跳过；运行中可点界面「跳过当前」立即结束当前任务")
            if (enabled.isEmpty()) {
                Engine.log("没有勾选任何任务，引擎停止（不会自动改成全选）")
                return
            }
            Engine.log("英雄轮换槽位候选：${TaskFlows.HERO_CANDIDATES.joinToString("、")}（按当日实际显示识别）")

            while (Engine.running) {
                val raw = RootCommand.capture()
                val bitmap = WidgetBank.soft(raw)
                val now = SystemClock.elapsedRealtime()
                val idx = Engine.taskIndex
                val task: TaskFlows.Task? = if (idx < enabled.size) enabled[idx] else null
                if (task == null) {
                    Engine.log("=== 全部 ${enabled.size} 项任务已完成，自动停止 ===")
                    if (bitmap !== raw) bitmap.recycle()
                    raw.recycle()
                    break
                }
                val st = RootCommand.stats(bitmap)
                val sig = st.signature
                val changed = sig != lastSig
                lastSig = sig

                if (Engine.skipRequested) {
                    Engine.skipRequested = false
                    Engine.taskIndex = idx + 1
                    flow.reset()
                    Engine.log("跳过当前「${task.name}」，进入下一项：" +
                        if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成")
                    if (bitmap !== raw) bitmap.recycle()
                    raw.recycle()
                    Thread.sleep(TaskFlows.CYCLE_FAST_MS)
                    continue
                }

                val status = "运行中：${task.name} (${idx + 1}/${enabled.size}) [${flow.stateLabel}]" +
                    if (WidgetBank.hit("daily_tab", bitmap)) " [日常活动页]" else ""
                Engine.status = status
                Engine.scene = flow.stateLabel
                Engine.lastOcr = "视觉识别：模板${WidgetBank.count}张 · 帧签名$sig"
                if (status != lastStatus) { lastStatus = status; Engine.log(status) }

                var sleep = if (changed) TaskFlows.CYCLE_FAST_MS else TaskFlows.CYCLE_MS
                val action = flow.next(bitmap, task, now, sig)
                if (action != null) {
                    when (action.kind) {
                        "tap", "done" -> {
                            if (action.x != 0 || action.y != 0) {
                                val key = "${action.x},${action.y}"
                                val same = key == lastTapKey
                                val intervalOk = now - lastClickAt >= TaskFlows.CLICK_INTERVAL_MS
                                val retryOk = same && now - lastClickAt >= TaskFlows.SAME_TARGET_RETRY_MS
                                if (intervalOk && (!same || retryOk)) {
                                    val x = (action.x + Random.nextInt(-2, 3)).coerceIn(6, bitmap.width - 6)
                                    val y = (action.y + Random.nextInt(-2, 3)).coerceIn(6, bitmap.height - 6)
                                    val r = RootCommand.tap(x, y)
                                    lastClickAt = now; lastTapKey = key
                                    Engine.lastAction = "点击($x,$y) ${action.reason} / $r"
                                    Engine.log("→ ${Engine.lastAction}")
                                    sleep = TaskFlows.CYCLE_FAST_MS
                                } else {
                                    Engine.log("节流中，暂不点击：${action.reason}")
                                    sleep = TaskFlows.CYCLE_FAST_MS
                                }
                            }
                            if (action.finishTask) {
                                Engine.taskIndex = idx + 1
                                // v7.3: 超时保护触发时明确标注「未完成」，别再冒充任务完成。
                                val tag = if (action.reason.contains("超时")) "超时保护结束（未完成）" else "完成"
                                Engine.log("任务「${task.name}」$tag，进入下一项：" +
                                    if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成")
                                flow.reset()
                            }
                        }
                        "scroll" -> {
                            val r = if (action.scrollUp) RootCommand.swipe(
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_FROM_Y,
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_TO_Y,
                                UiCalibration.SCROLL_DURATION_MS
                            ) else RootCommand.swipe(
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_TO_Y,
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_FROM_Y,
                                UiCalibration.SCROLL_DURATION_MS
                            )
                            Engine.lastAction = "滚动 长按慢拖 ${UiCalibration.SCROLL_DURATION_MS}ms / $r"
                            Engine.log("→ ${Engine.lastAction}；${action.reason}")
                            sleep = TaskFlows.CYCLE_FAST_MS
                        }
                        "skip" -> {
                            Engine.log("跳过：${action.reason}")
                            if (action.finishTask) {
                                Engine.taskIndex = idx + 1
                                flow.reset()
                            }
                        }
                        "wait" -> {
                            if (sleep < TaskFlows.CYCLE_SLOW_MS && !action.fast) sleep = TaskFlows.CYCLE_SLOW_MS
                        }
                        else -> Engine.log(action.reason)
                    }
                    if (action.fast) sleep = TaskFlows.CYCLE_FAST_MS
                }
                if (bitmap !== raw) bitmap.recycle()
                raw.recycle()
                Thread.sleep(sleep)
            }
        } catch (e: Exception) {
            Engine.log("!! 引擎异常停止：${e.javaClass.simpleName} ${e.message}")
            Engine.status = "异常停止：${e.message}"
        } finally {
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
