package com.mumutianlong.assistant

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class TextLine(val text: String, val box: Rect) {
    val cx: Int get() = box.centerX()
    val cy: Int get() = box.centerY()
}

/** Which pre-processing variant produced the lines, for diagnostics. */
data class OcrOutcome(val lines: List<TextLine>, val variant: String, val rawCount: Int)

/** Bundled Chinese OCR model, no Google Play Services download required. */
class OcrEngine {
    private val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())

    fun read(bitmap: Bitmap): List<TextLine> {
        val latch = CountDownLatch(1)
        var lines: List<TextLine> = emptyList()
        var error: String? = null
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { vision: Text ->
                    val found = ArrayList<TextLine>()
                    val blocks: List<Text.TextBlock> = vision.textBlocks
                    for (block in blocks) {
                        val blockLines: List<Text.Line> = block.lines
                        for (line in blockLines) {
                            val box: Rect? = line.boundingBox
                            val s: String = line.text.trim()
                            if (box != null && s.isNotEmpty()) found.add(TextLine(s, Rect(box)))
                        }
                    }
                    lines = found
                    latch.countDown()
                }
                .addOnFailureListener { e: Exception ->
                    error = e.message
                    latch.countDown()
                }
        } catch (e: Exception) {
            return emptyList()
        }
        if (!latch.await(12, TimeUnit.SECONDS)) return emptyList()
        if (error != null) throw IllegalStateException("OCR失败：$error")
        return lines
    }

    /**
     * Try the raw frame first; when the game's outlined/gradient fonts defeat the
     * recognizer, retry on pre-processed variants and map boxes back to the
     * original capture so Brain can still use real coordinates.
     */
    fun readSmart(bitmap: Bitmap): OcrOutcome {
        val base = read(bitmap)
        if (base.size >= 4) return OcrOutcome(base, "原图", base.size)
        val scale = 1.6f
        var best: List<TextLine> = base
        var label = "原图"
        try {
            val boosted = ImageBoost.contrast(bitmap, scale, 1.75f, -18f)
            val found = read(boosted).map { line: TextLine ->
                TextLine(line.text, ImageBoost.unscale(line.box, scale, bitmap.width, bitmap.height))
            }
            boosted.recycle()
            if (found.size > best.size) { best = found; label = "对比增强×1.6" }
        } catch (_: Exception) {}
        if (best.size < 4) {
            try {
                val binary = ImageBoost.binarize(bitmap, scale, 132)
                val found = read(binary).map { line: TextLine ->
                    TextLine(line.text, ImageBoost.unscale(line.box, scale, bitmap.width, bitmap.height))
                }
                binary.recycle()
                if (found.size > best.size) { best = found; label = "二值化×1.6" }
            } catch (_: Exception) {}
        }
        return OcrOutcome(best, label, base.size)
    }

    fun close() { try { recognizer.close() } catch (_: Exception) {} }
}
