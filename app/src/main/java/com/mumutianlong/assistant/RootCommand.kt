package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The whole engine is built on root shell commands instead of an AccessibilityService.
 * `screencap -p` gives us the real framebuffer (FLAG_SECURE cannot block it) and
 * `input tap` injects a real touch at framebuffer coordinates, no service binding needed.
 */
object RootCommand {

    class CmdException(message: String) : Exception(message)

    data class Result(val exit: Int, val output: String)

    /** stdout must be drained in parallel, otherwise a full pipe blocks the child process. */
    private val readerPool = Executors.newCachedThreadPool()

    fun exec(command: String, timeoutMs: Long = 10000L): Result {
        val process = try {
            ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        } catch (e: Exception) {
            throw CmdException("无法启动 su：${e.message}（确认已 root 并给本应用授权）")
        }
        val future = readerPool.submit(Callable {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        })
        return try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                future.cancel(true)
                throw CmdException("命令超时 ${timeoutMs}ms：$command")
            }
            val out = try { future.get(3000L, TimeUnit.MILLISECONDS).trim() } catch (_: Exception) { "" }
            Result(process.exitValue(), out)
        } catch (e: CmdException) {
            throw e
        } catch (e: Exception) {
            throw CmdException("命令异常 ${e.message}")
        } finally {
            process.destroy()
        }
    }

    fun execOrThrow(command: String, timeoutMs: Long = 10000L): String {
        val r = exec(command, timeoutMs)
        if (r.exit != 0) throw CmdException("命令失败(exit=${r.exit})：$command -> ${r.output.take(200)}")
        return r.output
    }

    /** Verifies root actually works, not just that `su` exists. */
    fun checkRoot(): String {
        val r = exec("id", 8000L)
        if (r.exit != 0 || !r.output.contains("uid=0")) {
            throw CmdException("未获得 root：exit=${r.exit} 输出=${r.output.take(200)}")
        }
        return r.output
    }

    /** Reads PNG bytes straight from screencap stdout, so no storage permission is needed. */
    fun capture(): Bitmap {
        val process = try {
            ProcessBuilder("su", "-c", "screencap -p").start()
        } catch (e: Exception) {
            throw CmdException("无法启动 screencap：${e.message}")
        }
        val future = readerPool.submit(Callable { process.inputStream.use { it.readBytes() } })
        val raw = try {
            if (!process.waitFor(15000L, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                future.cancel(true)
                throw CmdException("screencap 超时（可能被 root 授权弹窗阻塞）")
            }
            future.get(5000L, TimeUnit.MILLISECONDS)
        } catch (e: CmdException) {
            throw e
        } catch (e: Exception) {
            throw CmdException("screencap 读取失败：${e.message}")
        } finally {
            process.destroy()
        }
        if (raw.size < 1000) throw CmdException("screencap 输出为空(${raw.size}字节)")
        var start = -1
        for (i in 0 until raw.size - 4) {
            if (raw[i] == 0x89.toByte() && raw[i + 1] == 0x50.toByte() &&
                raw[i + 2] == 0x4E.toByte() && raw[i + 3] == 0x47.toByte()
            ) { start = i; break }
        }
        if (start < 0) throw CmdException("screencap 输出不是 PNG：${String(raw.take(120).toByteArray(), Charsets.UTF_8)}")
        val bitmap = BitmapFactory.decodeByteArray(raw, start, raw.size - start)
            ?: throw CmdException("截图 PNG 解码失败")
        return bitmap
    }

    fun tap(x: Int, y: Int): String {
        val r = exec("input tap $x $y", 8000L)
        if (r.exit != 0 || r.output.contains("Error", true) || r.output.contains("not found", true)) {
            throw CmdException("点击失败 input tap $x $y -> exit=${r.exit} ${r.output.take(200)}")
        }
        return if (r.output.isBlank()) "ok" else r.output.take(120)
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 400): String {
        val r = exec("input swipe $x1 $y1 $x2 $y2 $durationMs", 8000L)
        if (r.exit != 0) throw CmdException("滑动失败：${r.output.take(200)}")
        return if (r.output.isBlank()) "ok" else r.output.take(120)
    }
}
