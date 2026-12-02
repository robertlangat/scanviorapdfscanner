package com.mobitechtechnologies.scanviora.export

import android.content.Context
import android.graphics.Bitmap
import com.mobitechtechnologies.scanviora.core.DocxWriter
import com.mobitechtechnologies.scanviora.core.FileNames
import com.mobitechtechnologies.scanviora.core.OcrLine
import com.mobitechtechnologies.scanviora.core.PageEdits
import com.mobitechtechnologies.scanviora.core.Watermark
import com.mobitechtechnologies.scanviora.editing.AnnotationRenderer
import com.mobitechtechnologies.scanviora.imaging.ImageOps
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val label: String, val extension: String, val mime: String) {
    PDF("PDF", "pdf", "application/pdf"),
    SEARCHABLE_PDF("Searchable PDF", "pdf", "application/pdf"),
    JPG("JPG images", "jpg", "image/jpeg"),
    DOCX("Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    TXT("Plain text (.txt)", "txt", "text/plain"),
}

enum class ExportQuality(val label: String, val maxSide: Int, val jpeg: Int) {
    SMALL("Small", 1200, 70), STANDARD("Standard", 1700, 82), HIGH("High", 2000, 92)
}

data class ExportPage(
    val number: Int,
    val image: File,
    val text: String?,
    val lines: List<OcrLine>,
    val edits: PageEdits,
)

data class ExportRequest(
    val title: String,
    val fileName: String,
    val format: ExportFormat,
    val quality: ExportQuality,
    val pages: List<ExportPage>,
    val watermark: Watermark?,
    val includeAnnotations: Boolean = true,
    /** When non-empty, the PDF is AES-256 encrypted and readers must prompt for this password. */
    val pdfPassword: String? = null,
)

/** Output of an export: one file, or several for JPG (plus a zip for single-file saving). */
data class ExportResult(val files: List<File>, val mime: String, val saveFile: File, val saveMime: String)

class Exporter(private val context: Context) {

    private fun outDir(): File = File(context.cacheDir, "exports/${System.currentTimeMillis()}").apply { mkdirs() }

    fun export(req: ExportRequest): ExportResult {
        require(req.pages.isNotEmpty()) { "Select at least one page." }
        val base = FileNames.sanitize(req.fileName.removeSuffix(".${req.format.extension}"))
        val dir = outDir()
        return when (req.format) {
            ExportFormat.PDF, ExportFormat.SEARCHABLE_PDF -> {
                val f = File(dir, "$base.pdf")
                writePdf(req, f, textLayer = req.format == ExportFormat.SEARCHABLE_PDF)
                ExportResult(listOf(f), req.format.mime, f, req.format.mime)
            }
            ExportFormat.JPG -> {
                val files = req.pages.mapIndexed { i, p ->
                    val f = File(dir, if (req.pages.size == 1) "$base.jpg" else "$base-${(i + 1).toString().padStart(2, '0')}.jpg")
                    val bmp = pageBitmap(req, p)
                    FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, req.quality.jpeg, it) }
                    bmp.recycle(); f
                }
                if (files.size == 1) ExportResult(files, "image/jpeg", files[0], "image/jpeg")
                else {
                    val zip = File(dir, "$base.zip")
                    ZipOutputStream(FileOutputStream(zip)).use { z -> files.forEach { f -> z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() } }
                    ExportResult(files, "image/jpeg", zip, "application/zip")
                }
            }
            ExportFormat.DOCX -> {
                val f = File(dir, "$base.docx")
                val pages = req.pages.map { p ->
                    DocxWriter.Page("Page ${p.number}", DocxWriter.paragraphsOf(p.text.orEmpty()).ifEmpty { listOf("(No text recognized on this page)") })
                }
                FileOutputStream(f).use { DocxWriter.write(req.title, pages, it) }
                ExportResult(listOf(f), req.format.mime, f, req.format.mime)
            }
            ExportFormat.TXT -> {
                val f = File(dir, "$base.txt")
                f.writeText(req.pages.joinToString("\n\n") { p -> "--- Page ${p.number} ---\n\n${p.text.orEmpty().trim()}" } + "\n")
                ExportResult(listOf(f), req.format.mime, f, req.format.mime)
            }
        }
    }

    private fun pageBitmap(req: ExportRequest, p: ExportPage): Bitmap {
        val src = ImageOps.decodeFile(p.image, req.quality.maxSide) ?: throw IllegalStateException("Page ${p.number} image is missing")
        val scaled = ImageOps.scaleDown(src, req.quality.maxSide)
        val edits = if (req.includeAnnotations) p.edits else PageEdits()
        val flat = AnnotationRenderer.flatten(scaled, edits, req.watermark)
        if (flat !== scaled) scaled.recycle()
        return flat
    }

    private fun writePdf(req: ExportRequest, out: File, textLayer: Boolean) {
        PDDocument().use { doc ->
            val font: PDFont = PDType1Font.HELVETICA
            val encodable = HashMap<Char, Boolean>()
            for (p in req.pages) {
                val bmp = pageBitmap(req, p)
                // Page is A4-width; height follows the scan's aspect ratio.
                val pw = PDRectangle.A4.width
                val ph = pw * bmp.height / bmp.width
                val page = PDPage(PDRectangle(pw, ph))
                doc.addPage(page)
                val image = JPEGFactory.createFromImage(doc, bmp, req.quality.jpeg / 100f)
                bmp.recycle()
                PDPageContentStream(doc, page).use { cs ->
                    cs.drawImage(image, 0f, 0f, pw, ph)
                    if (textLayer) writeInvisibleText(cs, font, encodable, p, pw, ph)
                }
            }
            if (!req.pdfPassword.isNullOrEmpty()) {
                val owner = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                val policy = StandardProtectionPolicy(owner, req.pdfPassword, AccessPermission())
                policy.encryptionKeyLength = 256
                doc.protect(policy)
            }
            doc.documentInformation.title = req.title
            doc.documentInformation.creator = "Scanviora"
            doc.save(out)
        }
    }

    /**
     * Writes OCR text with rendering mode NEITHER (invisible) on top of the image,
     * positioned and horizontally scaled to each recognized line's box, so the text
     * can be selected, copied and searched in any PDF viewer.
     */
    private fun writeInvisibleText(cs: PDPageContentStream, font: PDFont, cache: HashMap<Char, Boolean>, p: ExportPage, pw: Float, ph: Float) {
        fun safe(s: String) = buildString {
            for (ch in s) {
                val ok = cache.getOrPut(ch) { runCatching { font.encode(ch.toString()); true }.getOrDefault(false) }
                append(if (ok) ch else if (ch.isWhitespace()) ' ' else '?')
            }
        }
        val lines: List<OcrLine> = p.lines.ifEmpty {
            // Text from an imported PDF's text layer has no boxes: spread lines down the page.
            val raw = p.text.orEmpty().lines().filter { it.isNotBlank() }
            val step = if (raw.isEmpty()) 0f else 0.9f / raw.size
            raw.mapIndexed { i, t -> OcrLine(t, 0.05f, 0.05f + i * step, 0.95f, 0.05f + i * step + step * 0.8f) }
        }
        if (lines.isEmpty()) return
        cs.beginText()
        cs.setRenderingMode(RenderingMode.NEITHER)
        for (line in lines) {
            val text = safe(line.text.trim()); if (text.isEmpty()) continue
            val boxW = (line.right - line.left) * pw
            val boxH = (line.bottom - line.top) * ph
            val size = (boxH * 0.85f).coerceIn(2f, 72f)
            val textW = font.getStringWidth(text) / 1000f * size
            if (textW <= 0f) continue
            cs.setFont(font, size)
            // Horizontal stretch is folded into the text matrix: [sx 0 0 1 x y].
            val sx = (boxW / textW).coerceIn(0.1f, 10f)
            cs.setTextMatrix(com.tom_roush.pdfbox.util.Matrix(sx, 0f, 0f, 1f, line.left * pw, ph - line.bottom * ph + boxH * 0.18f))
            cs.showText(text)
        }
        cs.endText()
    }
}
