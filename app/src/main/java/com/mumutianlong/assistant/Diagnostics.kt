package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.io.File

/**
 * Runs automatically on launch. Four lamps on the UI are fed from Engine.diag*.
 * v4.1: separates "is the OCR model working" from "does the captured frame
 * actually contain pixels", so a blank screencap can no longer be mistaken
 * for an OCR/keyword problem.
 */
object Diagnostics {

    fun run(dir: File, emit: (String) -> Unit) {
        if (Engine.diagRunning) return
        Engine.diagRunning = true
        Engine.diagRoot = 0; Engine.diagCapture = 0
        Engine.diagOcr = 0; Engine.diagInject = 0
        Engine.diagMessage = "正在检测环境…"
        emit("=== 自动环境诊断开始（v7.3：实机控件模板 + 固定流程 + 自己点按钮 + 点击提速）===")

        // 1. Root channel, with automatic fallback
        try {
            val id = RootCommand.probeRoot()
            Engine.diagRoot = 1
            emit("[1/5] ROOT 通道 OK：${id.lines().firstOrNull().orEmpty()}")
        } catch (e: Exception) {
            Engine.diagRoot = 2
            emit("[1/5] ROOT 通道失败：${e.message}")
            if (TapAccessibilityService.ready()) {
                RootCommand.channel = RootCommand.CH_ACCESS
                RootCommand.channelDetail = "无障碍手势 + 无障碍截图"
                emit("      → 已自动切换到无障碍兼容通道")
            } else {
                emit("      → 无障碍服务未开启，请点主界面「兼容模式」按钮开启")
            }
        }

        // 2. Injection capability
        if (RootCommand.channel == RootCommand.CH_ROOT) {
            try {
                val r = RootCommand.exec("command -v input || which input", 8000L)
                Engine.diagInject = if (r.exit == 0) 1 else 2
                emit("[2/5] input 注入命令：${if (r.exit == 0) "OK" else "异常"} ${r.output.ifBlank { "(无输出)" }}")
            } catch (e: Exception) {
                Engine.diagInject = 2
                emit("[2/5] input 注入命令失败：${e.message}")
            }
        } else if (RootCommand.channel == RootCommand.CH_ACCESS) {
            Engine.diagInject = 1
            emit("[2/5] 注入方式：无障碍手势 dispatchGesture")
        } else {
            Engine.diagInject = 2
            emit("[2/5] 注入能力不可用：ROOT 与无障碍通道均未就绪")
        }

        val ocr = OcrEngine()
        var bitmap: Bitmap? = null
        try {
            // 3. Capture + frame health
            bitmap = RootCommand.capture()
            Engine.diagCapture = 1
            val st = RootCommand.stats(bitmap)
            emit("[3/5] 截图 OK：${bitmap.width}x${bitmap.height}（截图通道 ${RootCommand.shotChannel}）")
            emit("      帧统计：${st.summary()} 签名=${st.signature}")
            val path = RootCommand.saveCapture(bitmap, dir, "diag_capture.png")
            emit("      已保存当前帧：$path（可回传此图用于校准）")
            if (st.blank) emit("      !! 该帧疑似空白/冻结帧：screencap 可能读不到模拟器 GPU 渲染层")
        } catch (e: Exception) {
            Engine.diagCapture = 2
            emit("[3/5] 截图失败：${e.message}")
        }

        // 4. OCR model self-check on a synthetic Chinese image, then on the real frame
        try {
            val probe = Bitmap.createBitmap(640, 160, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(probe)
            canvas.drawColor(Color.WHITE)
            val paint = Paint().apply {
                color = Color.BLACK; textSize = 58f; isAntiAlias = true
                typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText("每日任务 领取", 24f, 105f, paint)
            val modelLines = ocr.read(probe)
            val modelText = modelLines.joinToString(" | ") { it.text }
            probe.recycle()
            if (modelLines.isEmpty()) {
                Engine.diagOcr = 2
                emit("[4/5] !! OCR 模型自检失败：连合成中文图「每日任务 领取」都识别不出文字")
                emit("      结论：中文 OCR 模型未正常工作（依赖打包/初始化问题），与游戏画面无关")
            } else {
                Engine.diagOcr = 1
                emit("[4/5] OCR 模型自检 OK：合成图读出「$modelText」")
            }
            val bmp = bitmap
            if (bmp == null) {
                emit("      真实帧 OCR：跳过（无截图）")
            } else {
                val out = ocr.readSmart(bmp)
                val lines = out.lines
                val tail = if (lines.isNotEmpty()) {
                    " → " + lines.take(8).joinToString(" | ") { it.text }
                } else {
                    "（增强识别仍为 0 行：游戏字体为描边/艺术字，引擎将启用坐标脚本兜底）"
                }
                emit("      真实帧 OCR：${lines.size} 行 [${out.variant}]，原图 ${out.rawCount} 行$tail")
            }
        } catch (e: Exception) {
            Engine.diagOcr = 2
            emit("[4/5] OCR 自检异常：${e.message}")
        }

        // 5. Accessibility screenshot comparison
        if (TapAccessibilityService.ready()) {
            try {
                val a = TapAccessibilityService.screenshot()
                if (a == null) {
                    emit("[5/5] 无障碍截图：失败（takeScreenshot 被拒绝）")
                } else {
                    val sa = RootCommand.stats(a)
                    emit("[5/5] 无障碍截图 OK：${a.width}x${a.height}；${sa.summary()} 签名=${sa.signature}")
                    emit("      已保存：${RootCommand.saveCapture(a, dir, "diag_access.png")}")
                    val rs = bitmap?.let { RootCommand.stats(it) }
                    if (rs != null && rs.blank && !sa.blank) {
                        RootCommand.shotChannel = RootCommand.SHOT_ACCESS
                        RootCommand.shotDetail = "诊断判定：ROOT 帧空白，改用无障碍截图"
                        emit("      → 已把截图通道固定为「无障碍截图」，注入仍用 ${RootCommand.channel}")
                    }
                    a.recycle()
                }
            } catch (e: Exception) {
                emit("[5/5] 无障碍截图异常：${e.message}")
            }
        } else {
            emit("[5/5] 无障碍截图：服务未连接（点「兼容模式」开启后可用作截图备用通道）")
        }

        bitmap?.recycle()
        ocr.close()

        // Real tap verification on an empty area of the assistant UI (never touches the game).
        if (Engine.diagInject == 1 && Engine.diagCapture == 1) {
            try {
                val v = RootCommand.verifyTap(1000, 660)
                emit("[验证] 实际注入一次空白区点击 (1000,660)：$v")
            } catch (e: Exception) {
                Engine.diagInject = 2
                emit("[验证] 实际注入失败：${e.message}")
            }
        }

        val ok = Engine.diagCapture == 1 && Engine.diagOcr == 1 && Engine.diagInject == 1
        Engine.diagMessage = if (ok) {
            "环境就绪 · 注入 ${RootCommand.channel} / 截图 ${RootCommand.shotChannel} · 可点「开始」"
        } else {
            "环境未就绪 · ${RootCommand.channelDetail}"
        }
        emit("=== 诊断结论：${Engine.diagMessage} ===")
        Engine.diagRunning = false
    }
}
