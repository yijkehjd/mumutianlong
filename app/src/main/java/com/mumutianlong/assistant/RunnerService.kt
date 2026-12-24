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
 * v6.0 main loop: real-frame icon template matching + the FIXED daily flow.
 * No OCR on the hot path (the game's TTF art fonts give 0 lines and cost ~45s/frame).
 *
 * Fixed flow lives in DailyNavigator and must be kept in every future version:
 * 活动 → 日常活动 → find card → long-press slow drag if absent → 参加.
 */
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
        StageJournal.attach(filesDir)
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
        return if (out.isEmpty()) TaskFlows.ALL else out
    }

    private fun loop() {
        val matcher = IconMatcher(this)
        val nav = DailyNavigator(matcher)
        val enabled = loadEnabled()
        val done = HashMap<String, Int>()
        var lastClickAt = 0L
        var lastTapKey = ""
        var lastStatus = ""
        try {
            Engine.log("=== 引擎启动（v6.0 · 实机图标模板 + 固定流程）===")
            Engine.log("固定流程：① 点活动 → ② 日常活动 → ③ 找卡片 → ④ 没有就长按慢拖滚动 → ⑥ 点参加")
            Engine.log("图标模板 ${matcher.templateCount} 张（1280×720 实机裁切）；OCR 仅用于诊断，不在主循环")
            try {
                Engine.log("操作通道：${RootCommand.ensureChannel()}")
            } catch (e: Exception) {
                Engine.log("!! 无可用操作通道：${e.message}")
                throw e
            }
            val probe = RootCommand.capture()
            Engine.log("截图通道通过：${probe.width}x${probe.height}（${RootCommand.shotChannel}）${RootCommand.stats(probe).summary()}")
            probe.recycle()
            Engine.log("已启用 ${enabled.size} 项任务：" + enabled.joinToString("、") { it.name })
            Engine.log("英雄轮换槽位候选：${TaskFlows.HERO_CANDIDATES.joinToString("、")}（按当日实际显示识别）")

            while (Engine.running) {
                val bitmap = RootCommand.capture()
                val now = SystemClock.elapsedRealtime()
                val idx = Engine.taskIndex
                val task: TaskFlows.Task? = if (idx < enabled.size) enabled[idx] else null
                if (task == null) {
                    Engine.log("=== 全部 ${enabled.size} 项任务已完成，自动停止 ===")
                    bitmap.recycle()
                    break
                }

                val onPage = VisualDetector.isActivityPage(bitmap)
                val daily = onPage && VisualDetector.isDailyTab(bitmap)
                val hits = if (onPage) matcher.find(bitmap) else emptyList()
                val joinStates = if (daily) VisualDetector.joinGrid(bitmap) else emptyList()
                Engine.lastOcr = if (hits.isEmpty()) "视觉识别：当前屏无模板命中"
                else "视觉识别：" + hits.joinToString(" | ") { "${it.name}(${"%.2f".format(it.score)})" }
                val status = "运行中：${task.name} (${idx + 1}/${enabled.size}) [${nav.stateLabel}]" +
                    if (onPage) " [活动页${if (daily) "/日常" else ""} 命中${hits.size}卡 参加${joinStates.count { it.state == "参加" }} 已完成${joinStates.count { it.state == "已完成" }}]" else ""
                Engine.status = status
                if (status != lastStatus) {
                    lastStatus = status
                    Engine.log(status)
                }

                val action = nav.next(bitmap, task, now)
                if (action != null) {
                    when (action.kind) {
                        "tap" -> {
                            val key = "${action.x},${action.y}"
                            val same = key == lastTapKey
                            val intervalOk = now - lastClickAt >= TaskFlows.CLICK_INTERVAL_MS
                            val retryOk = same && now - lastClickAt >= TaskFlows.SAME_TARGET_RETRY_MS
                            if (intervalOk && (!same || retryOk)) {
                                val jx = Random.nextInt(-3, 4)
                                val jy = Random.nextInt(-3, 4)
                                val x = (action.x + jx).coerceIn(6, bitmap.width - 6)
                                val y = (action.y + jy).coerceIn(6, bitmap.height - 6)
                                val r = RootCommand.tap(x, y)
                                lastClickAt = now
                                lastTapKey = key
                                Engine.lastAction = "点击($x,$y) ${action.reason} / $r"
                                Engine.log("→ ${Engine.lastAction}")
                            } else {
                                Engine.log("节流中，暂不点击：${action.reason}")
                            }
                        }
                        "scroll" -> {
                            val r = RootCommand.swipe(
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_FROM_Y,
                                UiCalibration.SCROLL_X, UiCalibration.SCROLL_TO_Y,
                                UiCalibration.SCROLL_DURATION_MS
                            )
                            Engine.lastAction = "滚动 长按慢拖 ${UiCalibration.SCROLL_DURATION_MS}ms / $r"
                            Engine.log("→ ${Engine.lastAction}；${action.reason}")
                        }
                        "wait" -> Engine.log("等待：${action.reason}")
                        "skip" -> Engine.log("跳过：${action.reason}")
                        else -> Engine.log(action.reason)
                    }
                    if (action.finishTask) {
                        val n = (done[task.name] ?: 0) + 1
                        done[task.name] = n
                        Engine.log("任务「${task.name}」完成 $n/${task.limit}")
                        if (n >= task.limit) {
                            Engine.taskIndex = idx + 1
                            Engine.log("→ 进入下一项：${if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成"}")
                        }
                        nav.reset()
                    }
                }
                bitmap.recycle()
                Thread.sleep(TaskFlows.CYCLE_MS)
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
