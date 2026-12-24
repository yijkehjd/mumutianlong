package com.mumutianlong.assistant

/** Runs automatically on launch. Four lamps on the UI are fed from Engine.diag*. */
object Diagnostics {

    fun run(emit: (String) -> Unit) {
        if (Engine.diagRunning) return
        Engine.diagRunning = true
        Engine.diagRoot = 0; Engine.diagCapture = 0
        Engine.diagOcr = 0; Engine.diagInject = 0
        Engine.diagMessage = "正在检测环境…"
        emit("=== 自动环境诊断开始 ===")

        // 1. Root channel, with automatic fallback
        try {
            val id = RootCommand.probeRoot()
            Engine.diagRoot = 1
            emit("[1/4] ROOT 通道 OK：${id.take(120)}")
        } catch (e: Exception) {
            Engine.diagRoot = 2
            emit("[1/4] ROOT 通道失败：${e.message}")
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
                emit("[2/4] input 注入命令：${if (r.exit == 0) "OK" else "异常"} ${r.output.ifBlank { "(无输出)" }}")
            } catch (e: Exception) {
                Engine.diagInject = 2
                emit("[2/4] input 注入命令失败：${e.message}")
            }
        } else if (RootCommand.channel == RootCommand.CH_ACCESS) {
            Engine.diagInject = 1
            emit("[2/4] 注入方式：无障碍手势 dispatchGesture")
        } else {
            Engine.diagInject = 2
            emit("[2/4] 注入能力不可用：ROOT 与无障碍通道均未就绪")
        }

        // 3. Screenshot + 4. OCR
        val ocr = OcrEngine()
        var bitmap: android.graphics.Bitmap? = null
        try {
            bitmap = RootCommand.capture()
            Engine.diagCapture = 1
            emit("[3/4] 截图 OK：${bitmap.width}x${bitmap.height}（通道 ${RootCommand.channel}）")
        } catch (e: Exception) {
            Engine.diagCapture = 2
            emit("[3/4] 截图失败：${e.message}")
        }
        val bmp = bitmap
        if (bmp == null) {
            Engine.diagOcr = 2
            emit("[4/4] OCR 跳过：无截图")
        } else {
            try {
                val lines = ocr.read(bmp)
                Engine.diagOcr = 1
                emit("[4/4] 中文 OCR OK：${lines.size} 行")
                if (lines.isNotEmpty()) emit("      前 8 行：" + lines.take(8).joinToString(" | ") { it.text })
            } catch (e: Exception) {
                Engine.diagOcr = 2
                emit("[4/4] OCR 失败：${e.message}")
            }
        }
        bmp?.recycle()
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
            "环境就绪 · 通道 ${RootCommand.channel} · 可点「开始」"
        } else {
            "环境未就绪 · ${RootCommand.channelDetail}"
        }
        emit("=== 诊断结论：${Engine.diagMessage} ===")
        Engine.diagRunning = false
    }
}
