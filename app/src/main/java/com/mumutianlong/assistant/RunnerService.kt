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

/** One tap request, produced either by Brain (OCR) or by ScriptFallback (coordinates). */
private data class Pending(
    val label: String,
    val x: Int,
    val y: Int,
    val reason: String,
    val completed: Boolean = false,
    val nextPhase: Phase? = null
)

/** Foreground loop: screenshot -> boosted OCR -> scene/phase -> tap (or script) -> wait. */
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
        // Compatibility with task lists saved by older versions (v4.2 had 13 entries).
        return if (out.isEmpty()) TaskFlows.ALL else out
    }

    private fun loop() {
        val ocr = OcrEngine()
        val ai = AiVisionClient(this)
        val script = ScriptFallback()
        val scriptEnabled = getSharedPreferences("assistant_state", Context.MODE_PRIVATE)
            .getBoolean(TaskFlows.PREF_SCRIPT, true)
        var stall = 0
        var lastClickAt = 0L
        var lastAiAt = 0L
        var lastDoneAt = 0L
        var lastTap = ""
        var blankFrames = 0
        var sameSignatureFrames = 0
        var lastSignature = 0L
        var lastCountLine = ""
        var zeroOcrFrames = 0
        var aiHinted = false
        var phase = Phase.LIST
        var phaseSince = SystemClock.elapsedRealtime()
        val done = HashMap<String, Int>()
        try {
            Engine.log("=== 引擎启动（v5.1 · 增强OCR + 坐标脚本兜底 + 资源线索词表）===")
            Engine.log("资源线索：${ResourceClues.GAME_VERSION} / ${ResourceClues.ENGINE}（AXP 路径 ${ResourceClues.AXPK_ENTRIES} 项，Unity 对象 ${ResourceClues.UNITY_OBJECTS} 个）")
            Engine.log("坐标脚本兜底：${if (scriptEnabled) "已开启" else "已关闭"}")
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
            Engine.phase = phase.name

            while (Engine.running) {
                val bitmap = RootCommand.capture()
                val w = bitmap.width
                val h = bitmap.height
                val outcome = ocr.readSmart(bitmap)
                val lines = outcome.lines
                val summary = lines.take(16).joinToString(" | ") { it.text }
                Engine.lastOcr = summary
                val scene = Brain.scene(lines, w, h)
                Engine.scene = scene
                val fs = RootCommand.stats(bitmap)
                if (fs.signature == lastSignature) sameSignatureFrames++ else sameSignatureFrames = 0
                lastSignature = fs.signature
                if (lines.isEmpty()) {
                    zeroOcrFrames++
                    Engine.log("本帧 OCR 无文字（识别方式 ${outcome.variant}，原图 ${outcome.rawCount} 行）；${fs.summary()}；截图 ${RootCommand.shotChannel}")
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
                        Engine.log("画面有内容但 OCR 无文字：可能是纯图形/艺术字界面")
                    }
                    if (zeroOcrFrames == TaskFlows.SCRIPT_ZERO_OCR_FRAMES) {
                        Engine.log(if (scriptEnabled) "!! OCR 连续 $zeroOcrFrames 帧无文字 → 启用坐标脚本兜底"
                        else "!! OCR 连续 $zeroOcrFrames 帧无文字（脚本兜底已关闭，继续等待）")
                    }
                    if (zeroOcrFrames == 3 && !aiHinted) {
                        aiHinted = true
                        Engine.log("提示：可在「AI 设置」填入免费 glm-4v-flash 的 Key 启用视觉兜底")
                    }
                } else {
                    zeroOcrFrames = 0
                    blankFrames = 0
                    script.reset()
                    val detail = Brain.detailScene(lines)
                    Engine.log("OCR ${lines.size} 行 [场景:$scene]" +
                        (if (detail != null) " [细分:$detail]" else "") +
                        " [识别:${outcome.variant}]：$summary")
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
                val useScript = scriptEnabled && task != null &&
                    zeroOcrFrames >= TaskFlows.SCRIPT_ZERO_OCR_FRAMES
                Engine.status = if (task != null)
                    "运行中：${task.name} (${idx + 1}/${enabled.size}) [${phase.label}/$scene]" +
                        if (useScript) " [脚本兜底]" else ""
                else "运行中：收尾 [$scene]"

                val now0 = SystemClock.elapsedRealtime()
                var pending: Pending? = null

                if (useScript) {
                    // OCR is blind: replay the calibrated coordinate sequence.
                    val t = task!!
                    val st = script.next(t, w, h, now0)
                    if (st != null) {
                        if (st.finished) {
                            val n = (done[t.name] ?: 0) + 1
                            done[t.name] = n
                            Engine.log("脚本完成「${t.name}」 $n/${t.limit}")
                            if (n >= t.limit) {
                                Engine.taskIndex = idx + 1
                                Engine.log("→ 进入下一项：${if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成"}")
                                script.reset()
                            }
                        }
                        if (st.x > 0) {
                            pending = Pending(st.label, st.x, st.y, st.reason)
                            Engine.log("脚本步骤 ${script.round + 1}：${st.label} → (${st.x},${st.y}) ${st.reason}")
                        } else {
                            Engine.log("脚本等待：${st.reason}")
                        }
                    }
                    stall = 0
                } else {
                    val decision = Brain.decide(lines, w, h, task, phase)
                    if (decision == null) {
                        stall++
                        Engine.log("无可点击目标（连续 $stall 帧）")
                    } else {
                        val next = decision.nextPhase
                        if (next != null && next != phase) {
                            phase = next
                            phaseSince = now0
                            Engine.phase = phase.name
                            Engine.log("阶段 → ${phase.label}（${decision.reason}）")
                        }
                        if (decision.skip && task != null) {
                            Engine.log("跳过「${task.name}」：${decision.reason}")
                            Engine.taskIndex = idx + 1
                            phase = Phase.LIST
                            phaseSince = now0
                            Engine.phase = phase.name
                            stall = 0
                        } else if (decision.wait) {
                            stall = 0
                            Engine.log("等待：${decision.reason}")
                        } else if (decision.x > 0 && decision.y > 0) {
                            stall = 0
                            pending = Pending(
                                decision.label, decision.x, decision.y, decision.reason,
                                decision.completed, null
                            )
                        } else {
                            stall++
                            Engine.log("决策无动作（连续 $stall 帧）：${decision.reason}")
                        }
                    }
                }

                val p = pending
                if (p != null) {
                    val key = "${p.label}@${p.x},${p.y}"
                    val sameKey = key == lastTap
                    val intervalOk = now0 - lastClickAt >= TaskFlows.CLICK_INTERVAL_MS
                    // A recovery tap must be retried even if the target never changes.
                    val retryOk = sameKey && now0 - lastClickAt >= TaskFlows.SAME_TARGET_RETRY_MS
                    if (intervalOk && (!sameKey || retryOk)) {
                        val jx = Random.nextInt(-4, 5)
                        val jy = Random.nextInt(-4, 5)
                        val x = (p.x + jx).coerceIn(6, w - 6)
                        val y = (p.y + jy).coerceIn(6, h - 6)
                        val r = RootCommand.tap(x, y)
                        lastClickAt = now0
                        lastTap = key
                        Engine.lastAction = "点击(${x},${y}) ${p.label} / ${p.reason} / $r"
                        Engine.log("→ ${Engine.lastAction}")
                        if (p.completed && task != null && now0 - lastDoneAt >= 6000L) {
                            lastDoneAt = now0
                            val n = (done[task.name] ?: 0) + 1
                            done[task.name] = n
                            Engine.log("任务「${task.name}」判定完成 $n/${task.limit}")
                            if (n >= task.limit) {
                                Engine.taskIndex = idx + 1
                                Engine.log("→ 进入下一项：${if (idx + 1 < enabled.size) enabled[idx + 1].name else "全部完成"}")
                            }
                        }
                    } else {
                        Engine.log("节流中，暂不点击：${p.label}" +
                            if (sameKey) "（同目标 ${TaskFlows.SAME_TARGET_RETRY_MS}ms 后允许重试）" else "")
                    }
                }

                // Field task: one round is a timeout, then return and start the next attempt.
                if (!useScript && task != null && task.fieldTimeoutMs > 0L && phase == Phase.FIELD &&
                    now0 - phaseSince >= task.fieldTimeoutMs
                ) {
                    val pt = UiCalibration.returnActivity(w, h)
                    val r = RootCommand.tap(pt.first, pt.second)
                    Engine.log("→ 野外一轮结束，返回活动列表(${pt.first},${pt.second}) $r")
                    val n = (done[task.name] ?: 0) + 1
                    done[task.name] = n
                    Engine.log("任务「${task.name}」完成 $n/${task.limit}（野外一轮超时）")
                    if (n >= task.limit) Engine.taskIndex = idx + 1
                    phase = Phase.RETURN
                    phaseSince = now0
                    Engine.phase = phase.name
                    stall = 0
                }

                if (!useScript && phase != Phase.LIST &&
                    now0 - phaseSince >= TaskFlows.PHASE_TIMEOUT_MS
                ) {
                    Engine.log("!! 阶段 ${phase.label} 超时，强制返回列表")
                    phase = Phase.RETURN
                    phaseSince = now0
                    Engine.phase = phase.name
                }

                if (!useScript && stall >= TaskFlows.RETURN_AFTER_STALL && scene != Scenes.LIST) {
                    val pt = UiCalibration.returnActivity(w, h)
                    val r = RootCommand.tap(pt.first, pt.second)
                    Engine.log("→ 长时间无目标，返回活动列表(${pt.first},${pt.second}) $r")
                    phase = Phase.LIST
                    phaseSince = now0
                    Engine.phase = phase.name
                    stall = 0
                }

                // Optional free vision fallback: also fires when OCR is blind.
                val now = SystemClock.elapsedRealtime()
                val needAi = stall >= 3 || zeroOcrFrames >= 3
                if (needAi && ai.available() && ai.throttleOk() &&
                    now - lastAiAt >= TaskFlows.AI_MIN_INTERVAL_MS && phase != Phase.FIELD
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
                        Engine.log("AI 兜底未给出可靠目标，降级为等待/脚本")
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
