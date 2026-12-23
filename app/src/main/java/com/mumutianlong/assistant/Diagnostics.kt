package com.mumutianlong.assistant

/** Five explicit checks so a "nothing happens" failure is always locatable. */
object Diagnostics {
    fun run(emit: (String) -> Unit) {
        emit("--- 环境自检开始 ---")
        emit("[1/5] root 权限")
        try {
            emit("    OK：${RootCommand.checkRoot()}")
        } catch (e: Exception) {
            emit("    失败：${e.message}")
            emit("--- 自检中止：未获得 root，后续全部不可用 ---")
            return
        }

        emit("[2/5] input 注入命令")
        try {
            val r = RootCommand.exec("command -v input || which input", 8000L)
            emit("    ${if (r.exit == 0) "OK" else "异常"}：${r.output.ifBlank { "(无输出)" }}")
        } catch (e: Exception) { emit("    失败：${e.message}") }

        emit("[3/5] screencap 截图")
        val ocr = OcrEngine()
        var bitmap: android.graphics.Bitmap? = null
        try {
            bitmap = RootCommand.capture()
            emit("    OK：${bitmap.width}x${bitmap.height}")
        } catch (e: Exception) {
            emit("    失败：${e.message}")
        }

        emit("[4/5] 中文 OCR")
        val bmp = bitmap
        if (bmp == null) {
            emit("    跳过：截图不可用")
        } else {
            try {
                val lines = ocr.read(bmp)
                emit("    OK：识别 ${lines.size} 行")
                if (lines.isEmpty()) emit("    提示：当前画面无文字，请切到游戏活动列表再测")
                else emit("    前 10 行：" + lines.take(10).joinToString(" | ") { it.text })
            } catch (e: Exception) {
                emit("    失败：${e.message}")
            }
        }
        bmp?.recycle()
        ocr.close()

        emit("[5/5] 实际点击测试（不自动执行）")
        emit("    请点「测试点击」按钮，观察游戏内是否有触摸反馈")
        emit("--- 自检结束 ---")
    }
}
