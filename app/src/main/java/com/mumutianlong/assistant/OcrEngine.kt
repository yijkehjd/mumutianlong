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

    fun close() { try { recognizer.close() } catch (_: Exception) {} }
}
