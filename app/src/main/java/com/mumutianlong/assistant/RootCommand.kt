package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Multi-channel driver. Primary: root shell (`screencap -p` + `input tap`).
 * Fallback: AccessibilityService gesture + screenshot, used automatically when
 * `su` is missing or denied (common on emulators with a "root switch").
 */
object RootCommand {

    const val CH_ROOT = "ROOT 直驱"
    const val CH_ACCESS = "无障碍兼容"
    const val CH_NONE = "不可用"

    @Volatile var channel = CH_NONE
    @Volatile var channelDetail = "尚未检测"

    class CmdException(message: String) : Exception(message)
    data class Result(val exit: Int, val output: String)

    private val readerPool = Executors.newCachedThreadPool()

    private val SU_CANDIDATES: List<List<String>> = listOf(
        listOf("su"),
        listOf("/system/bin/su"),
        listOf("/system/xbin/su"),
        listOf("/sbin/su"),
        listOf("/magisk/.core/bin/su"),
        listOf("/debug_ramdisk/su")
    )

    @Volatile private var suPrefix: List<String>? = null

    private fun runWith(prefix: List<String>, command: String, timeoutMs: Long): Result {
        val args = ArrayList<String>(prefix)
        args.add("-c")
        args.add(command)
        val process = try {
            ProcessBuilder(args).redirectErrorStream(true).start()
        } catch (e: Exception) {
            throw CmdException("无法启动 ${prefix.joinToString(" ")}：${e.message}")
        }
        val future = readerPool.submit(Callable {
            process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        })
        return try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly(); future.cancel(true)
                throw CmdException("命令超时 ${timeoutMs}ms：$command")
            }
            val out = try { future.get(3000L, TimeUnit.MILLISECONDS).trim() } catch (_: Exception) { "" }
            Result(process.exitValue(), out)
        } catch (e: CmdException) { throw e
        } catch (e: Exception) { throw CmdException("命令异常 ${e.message}")
        } finally { process.destroy() }
    }

    private fun runBytes(prefix: List<String>, command: String, timeoutMs: Long): ByteArray {
        val args = ArrayList<String>(prefix)
        args.add("-c"); args.add(command)
        val process = try {
            ProcessBuilder(args).start()
        } catch (e: Exception) { throw CmdException("无法启动 $command：${e.message}") }
        val future = readerPool.submit(Callable { process.inputStream.use { it.readBytes() } })
        return try {
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly(); future.cancel(true)
                throw CmdException("$command 超时")
            }
            future.get(5000L, TimeUnit.MILLISECONDS)
        } catch (e: CmdException) { throw e
        } catch (e: Exception) { throw CmdException("$command 读取失败：${e.message}")
        } finally { process.destroy() }
    }

    fun exec(command: String, timeoutMs: Long = 10000L): Result {
        val prefix = suPrefix ?: run { probeRoot(); suPrefix!! }
        return runWith(prefix, command, timeoutMs)
    }

    fun execOrThrow(command: String, timeoutMs: Long = 10000L): String {
        val r = exec(command, timeoutMs)
        if (r.exit != 0) throw CmdException("命令失败(exit=${r.exit})：$command -> ${r.output.take(200)}")
        return r.output
    }

    /** Tries every known su location; returns the root identity or a descriptive failure. */
    fun probeRoot(): String {
        val tried = ArrayList<String>()
        for (candidate in SU_CANDIDATES) {
            val label = candidate.joinToString(" ")
            tried.add(label)
            try {
                val r = runWith(candidate, "id", 6000L)
                if (r.exit == 0 && r.output.contains("uid=0")) {
                    suPrefix = candidate
                    channel = CH_ROOT
                    channelDetail = "$label · ${r.output.take(80)}"
                    return r.output
                }
            } catch (_: Exception) {}
        }
        throw CmdException("未找到可用 su（已尝试 ${tried.joinToString("、")}）。MuMu 请确认已开启 Root 权限并给本应用授权；也可启用无障碍兼容模式")
    }

    /** Root first, accessibility second. Never silently gives up. */
    fun ensureChannel(): String {
        if (channel == CH_ROOT) return channelDetail
        try {
            return probeRoot()
        } catch (e: CmdException) {
            if (TapAccessibilityService.ready()) {
                channel = CH_ACCESS
                channelDetail = "无障碍手势 + 无障碍截图"
                return channelDetail
            }
            channel = CH_NONE
            channelDetail = e.message ?: "root 不可用"
            throw e
        }
    }

    fun checkRoot(): String = probeRoot()

    private fun decodePng(raw: ByteArray): Bitmap? {
        if (raw.size < 1000) return null
        var start = -1
        for (i in 0 until raw.size - 4) {
            if (raw[i] == 0x89.toByte() && raw[i + 1] == 0x50.toByte() &&
                raw[i + 2] == 0x4E.toByte() && raw[i + 3] == 0x47.toByte()
            ) { start = i; break }
        }
        if (start < 0) return null
        return BitmapFactory.decodeByteArray(raw, start, raw.size - start)
    }

    fun capture(): Bitmap {
        if (channel == CH_ACCESS) {
            val b = TapAccessibilityService.screenshot()
                ?: throw CmdException("无障碍截图失败（系统可能拒绝 canTakeScreenshot）")
            return b
        }
        val prefix = suPrefix ?: run { probeRoot(); suPrefix!! }
        var last = ""
        for (cmd in listOf("screencap -p", "/system/bin/screencap -p", "sh -c 'screencap -p'")) {
            try {
                val b = decodePng(runBytes(prefix, cmd, 15000L))
                if (b != null) return b
                last = "$cmd 返回非 PNG 数据"
            } catch (e: Exception) { last = "$cmd -> ${e.message}" }
        }
        if (TapAccessibilityService.ready()) {
            channel = CH_ACCESS
            channelDetail = "截图自动降级为无障碍通道"
            TapAccessibilityService.screenshot()?.let { return it }
        }
        throw CmdException("截图所有通道均失败：$last")
    }

    private fun isInjectDenied(out: String): Boolean =
        out.contains("INJECT_EVENTS", true) || out.contains("Permission denial", true) ||
            out.contains("not allowed", true) || out.contains("SecurityException", true)

    fun tap(x: Int, y: Int): String {
        if (channel == CH_ACCESS) {
            val r = TapAccessibilityService.tap(x, y)
            if (r.startsWith("ok")) return r
            throw CmdException(r)
        }
        val prefix = suPrefix ?: run { probeRoot(); suPrefix!! }
        var last = ""
        for (cmd in listOf("input tap $x $y", "/system/bin/input tap $x $y", "sh -c 'input tap $x $y'")) {
            try {
                val r = runWith(prefix, cmd, 8000L)
                if (r.exit == 0 && !isInjectDenied(r.output)) return "ok:${cmd.take(26)}"
                last = "exit=${r.exit} ${r.output.take(120)}"
                if (isInjectDenied(r.output)) break
            } catch (e: Exception) { last = e.message ?: "" }
        }
        if (TapAccessibilityService.ready()) {
            channel = CH_ACCESS
            channelDetail = "注入被拒，已自动降级为无障碍手势"
            val r = TapAccessibilityService.tap(x, y)
            if (r.startsWith("ok")) return r
            last = r
        }
        throw CmdException("点击注入失败：$last")
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 400): String {
        if (channel == CH_ACCESS) return TapAccessibilityService.swipe(x1, y1, x2, y2, durationMs)
        val r = exec("input swipe $x1 $y1 $x2 $y2 $durationMs", 8000L)
        if (r.exit != 0) throw CmdException("滑动失败：${r.output.take(200)}")
        return "ok"
    }

    /** Quantified evidence that a tap really reached the game (game animation also causes diff). */
    fun verifyTap(x: Int, y: Int): String {
        val before = capture()
        val result = tap(x, y)
        Thread.sleep(700)
        val after = capture()
        val diff = localDiff(before, after, x, y)
        before.recycle(); after.recycle()
        return "$result；点击区域像素变化 ${"%.2f".format(diff)}%（仅作参考，游戏动画也会产生变化）"
    }

    private fun localDiff(a: Bitmap, b: Bitmap, x: Int, y: Int): Double {
        return try {
            val size = 120
            val left = (x - size / 2).coerceIn(0, (a.width - size).coerceAtLeast(0))
            val top = (y - size / 2).coerceIn(0, (a.height - size).coerceAtLeast(0))
            val w = size.coerceAtMost(a.width - left)
            val h = size.coerceAtMost(a.height - top)
            if (w <= 0 || h <= 0) return 0.0
            val sa = Bitmap.createScaledBitmap(Bitmap.createBitmap(a, left, top, w, h), 32, 32, false)
            val sb = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, left, top, w, h), 32, 32, false)
            var sum = 0.0
            for (py in 0 until 32) for (px in 0 until 32) {
                val ca = sa.getPixel(px, py); val cb = sb.getPixel(px, py)
                sum += abs((ca and 0xFF) - (cb and 0xFF))
                sum += abs(((ca shr 8) and 0xFF) - ((cb shr 8) and 0xFF))
                sum += abs(((ca shr 16) and 0xFF) - ((cb shr 16) and 0xFF))
            }
            sum / (32.0 * 32.0 * 3.0 * 255.0) * 100.0
        } catch (_: Exception) { 0.0 }
    }
}
