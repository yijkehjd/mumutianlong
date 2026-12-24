package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Multi-channel driver.
 * - Injection channel (`channel`): root `input tap`, or accessibility gesture.
 * - Capture channel (`shotChannel`): root `screencap -p`, or accessibility `takeScreenshot`.
 *
 * The two are deliberately decoupled: on some emulators (MuMu included) root
 * `screencap` returns a valid 1280x720 PNG whose content is blank or frozen,
 * while `input tap` works perfectly. In that case we keep root injection and
 * switch only the capture channel to the accessibility/SurfaceFlinger path.
 */
object RootCommand {

    const val CH_ROOT = "ROOT 直驱"
    const val CH_ACCESS = "无障碍兼容"
    const val CH_NONE = "不可用"

    const val SHOT_ROOT = "ROOT screencap"
    const val SHOT_ACCESS = "无障碍截图"

    @Volatile var channel = CH_NONE
    @Volatile var channelDetail = "尚未检测"

    /** Capture channel may differ from the injection channel. */
    @Volatile var shotChannel = SHOT_ROOT
    @Volatile var shotDetail = "尚未检测"
    @Volatile var lastRootCaptureError = ""

    class CmdException(message: String) : Exception(message)
    data class Result(val exit: Int, val output: String)

    /** Pixel-level health of one captured frame; used to detect blank/frozen frames. */
    data class FrameStats(
        val nonBlack: Double,
        val colors: Int,
        val mean: Double,
        val variance: Double,
        val signature: Long,
        val blank: Boolean
    ) {
        fun summary(): String =
            "非黑${"%.1f".format(nonBlack)}% 色数$colors 亮度${"%.0f".format(mean)} " +
                "方差${"%.1f".format(variance)}${if (blank) " [空白帧]" else ""}"
    }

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
                    channelDetail = "$label · ${r.output.lines().firstOrNull().orEmpty()}"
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
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return try { BitmapFactory.decodeByteArray(raw, start, raw.size - start, opts) }
        catch (_: Exception) { null }
    }

    /** Root-only capture. Returns null (with lastRootCaptureError set) when every variant fails. */
    private fun captureRoot(): Bitmap? {
        val prefix = suPrefix ?: run { probeRoot(); suPrefix!! }
        val errs = ArrayList<String>()
        for (cmd in listOf(
            "screencap -p",
            "/system/bin/screencap -p",
            "screencap -d 0 -p",
            "sh -c 'screencap -p'"
        )) {
            try {
                val b = decodePng(runBytes(prefix, cmd, 15000L))
                if (b != null && b.width > 0 && b.height > 0) return b
                errs.add("$cmd 返回非 PNG 数据")
            } catch (e: Exception) { errs.add("$cmd -> ${e.message}") }
        }
        lastRootCaptureError = errs.joinToString("；").take(400)
        return null
    }

    fun capture(): Bitmap {
        if (shotChannel == SHOT_ACCESS) {
            val b = TapAccessibilityService.screenshot()
            if (b != null) { shotDetail = "无障碍 takeScreenshot 正常"; return b }
            Engine.log("无障碍截图失败，临时回退 ROOT screencap")
            val r = captureRoot()
            if (r != null) { shotChannel = SHOT_ROOT; shotDetail = "临时回退 ROOT"; return r }
            throw CmdException("截图通道均失败：无障碍截图不可用；ROOT $lastRootCaptureError")
        }

        val root = captureRoot()
        if (root != null) {
            val rs = stats(root)
            // A blank or near-uniform frame means screencap is reading an empty
            // framebuffer on this emulator. Prefer the SurfaceFlinger-based path.
            if (rs.blank && TapAccessibilityService.ready()) {
                val a = TapAccessibilityService.screenshot()
                if (a != null) {
                    val accStats = stats(a)
                    if (!accStats.blank || accStats.colors > rs.colors + 8) {
                        root.recycle()
                        shotChannel = SHOT_ACCESS
                        shotDetail = "ROOT 帧异常(${rs.summary()})，自动切换；无障碍帧 ${accStats.summary()}"
                        Engine.log("!! 截图通道自动降级：$shotDetail")
                        return a
                    }
                    a.recycle()
                }
            }
            shotDetail = rs.summary()
            return root
        }

        if (TapAccessibilityService.ready()) {
            TapAccessibilityService.screenshot()?.let {
                shotChannel = SHOT_ACCESS
                shotDetail = "ROOT screencap 失败，自动切换无障碍截图"
                Engine.log("!! 截图通道自动降级：$shotDetail")
                return it
            }
        }
        throw CmdException("截图所有通道均失败：ROOT $lastRootCaptureError；无障碍服务未连接")
    }

    /** Switch capture channel manually; to = null toggles, otherwise force a channel. */
    fun switchShotChannel(to: String? = null): String {
        val target = to ?: if (shotChannel == SHOT_ROOT) SHOT_ACCESS else SHOT_ROOT
        if (target == SHOT_ACCESS && !TapAccessibilityService.ready()) {
            return "无法切换：无障碍兼容通道未连接，请先点「兼容模式」开启服务"
        }
        shotChannel = target
        shotDetail = "手动切换到 $target"
        Engine.log("截图通道已切换为 $target（注入通道仍为 $channel）")
        return shotDetail
    }

    /** Samples the frame; safe for hardware bitmaps and malformed captures. */
    fun stats(bitmap: Bitmap): FrameStats {
        try {
            val w = bitmap.width; val h = bitmap.height
            if (w <= 0 || h <= 0) return FrameStats(0.0, 0, 0.0, 0.0, 0L, true)
            val step = ((minOf(w, h) / 90).coerceAtLeast(1))
            val colors = HashSet<Int>()
            var count = 0; var nonBlack = 0; var sum = 0.0; var sumSq = 0.0; var sig = 0L
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val c = bitmap.getPixel(x, y)
                    val r = c and 0xFF; val g = (c shr 8) and 0xFF; val b = (c shr 16) and 0xFF
                    val lum = (r + g + b) / 3.0
                    count++; sum += lum; sumSq += lum * lum
                    if (r + g + b > 24) nonBlack++
                    colors.add(((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3))
                    sig = sig * 31 + (c and 0x00FFFFFF)
                    x += step
                }
                y += step
            }
            if (count == 0) return FrameStats(0.0, 0, 0.0, 0.0, 0L, true)
            val mean = sum / count
            val variance = (sumSq / count) - mean * mean
            val nb = nonBlack * 100.0 / count
            val blank = colors.size <= 4 || variance < 2.0 || nb < 1.0
            return FrameStats(nb, colors.size, mean, variance, sig, blank)
        } catch (_: Exception) {
            return FrameStats(0.0, 0, 0.0, 0.0, 0L, true)
        }
    }

    /** Persist a frame so the user can send it back for calibration. */
    fun saveCapture(bitmap: Bitmap, dir: File, name: String): String {
        return try {
            val soft = try {
                if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false)
                else bitmap
            } catch (_: Exception) { bitmap }
            val f = File(dir, name)
            FileOutputStream(f).use { soft.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (soft !== bitmap) soft.recycle()
            f.absolutePath
        } catch (e: Exception) { "保存失败：${e.message}" }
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
        val bs = stats(before)
        val result = tap(x, y)
        Thread.sleep(700)
        val after = capture()
        val afterStats = stats(after)
        val diff = localDiff(before, after, x, y)
        before.recycle(); after.recycle()
        return "$result；点击区域像素变化 ${"%.2f".format(diff)}%；" +
            "前帧 ${bs.summary()} 签名${bs.signature} / 后帧 ${afterStats.summary()} 签名${afterStats.signature}" +
            "（签名相同说明截图为冻结帧）"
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
