package com.mumutianlong.assistant

import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

/** Shared observable state between the foreground service and the UI. */
object Engine {
    @Volatile var running = false
    @Volatile var status = "未启动"
    @Volatile var taskIndex = 0
    /** Set by the UI 「跳过当前」button; consumed by RunnerService's loop. */
    @Volatile var skipRequested = false
    @Volatile var lastOcr = ""
    @Volatile var lastAction = ""
    @Volatile var scene = "未知界面"
    @Volatile var phase = "LIST"

    // Diagnostics: 0 = not tested, 1 = pass, 2 = fail
    @Volatile var diagRoot = 0
    @Volatile var diagCapture = 0
    @Volatile var diagOcr = 0
    @Volatile var diagInject = 0
    @Volatile var diagMessage = "正在检测环境…"
    @Volatile var diagRunning = false

    private val logs: MutableList<String> = Collections.synchronizedList(ArrayList())
    @Volatile var onLog: ((String) -> Unit)? = null
    @Volatile private var logFile: File? = null

    private val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun attach(dir: File) {
        logFile = File(dir, "mumutianlong.log")
    }

    fun logFile(): File? = logFile

    fun snapshot(): List<String> = synchronized(logs) { ArrayList(logs) }

    fun clear() {
        synchronized(logs) { logs.clear() }
        log("日志已清空")
    }

    fun log(message: String) {
        val line = "[${stamp.format(Date())}] $message"
        synchronized(logs) {
            logs.add(line)
            if (logs.size > 600) logs.removeAt(0)
        }
        try {
            logFile?.let { java.io.FileWriter(it, true).use { w -> w.write(line + "\n") } }
        } catch (_: Exception) {}
        try { onLog?.invoke(line) } catch (_: Exception) {}
    }
}
