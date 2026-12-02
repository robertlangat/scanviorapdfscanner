package com.mobitechtechnologies.scanviora.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mobitechtechnologies.scanviora.core.OcrLine
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

data class OcrResult(val text: String, val lines: List<OcrLine>)

/**
 * On-device OCR with Google ML Kit's bundled Latin-script recognizer: no network
 * and no Play Services model download needed. See [SUPPORTED_LANGUAGES_NOTE].
 */
class OcrEngine {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun recognize(bitmap: Bitmap): OcrResult {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        val w = bitmap.width.toFloat(); val h = bitmap.height.toFloat()
        val lines = mutableListOf<OcrLine>()
        for (block in result.textBlocks) for (line in block.lines) {
            val box = line.boundingBox ?: continue
            lines += OcrLine(line.text, box.left / w, box.top / h, box.right / w, box.bottom / h)
        }
        val text = result.textBlocks.joinToString("\n\n") { b -> b.lines.joinToString("\n") { it.text } }
        return OcrResult(text, lines)
    }

    companion object {
        const val SUPPORTED_LANGUAGES_NOTE =
            "On-device OCR uses Google ML Kit's Latin-script model. It recognizes languages written in the Latin alphabet, " +
                "for example English, Kiswahili, French, Spanish, Portuguese, German, Italian, Dutch, Indonesian and Turkish. " +
                "Non-Latin scripts (Arabic, Chinese, Devanagari, Japanese, Korean, Cyrillic) are not recognized in this version."

        fun linesToJson(lines: List<OcrLine>): String = JSONArray().apply {
            lines.forEach { put(JSONObject().put("t", it.text).put("l", it.left.toDouble()).put("u", it.top.toDouble()).put("r", it.right.toDouble()).put("b", it.bottom.toDouble())) }
        }.toString()

        fun linesFromJson(json: String?): List<OcrLine> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    OcrLine(o.getString("t"), o.getDouble("l").toFloat(), o.getDouble("u").toFloat(), o.getDouble("r").toFloat(), o.getDouble("b").toFloat())
                }
            }.getOrDefault(emptyList())
        }
    }
}
