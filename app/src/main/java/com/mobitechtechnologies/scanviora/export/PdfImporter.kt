package com.mobitechtechnologies.scanviora.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Renders each page of an imported PDF to a bitmap and pulls any existing text layer. */
class PdfImporter(private val context: Context) {

    class ImportException(message: String) : Exception(message)

    data class ImportedPage(val bitmap: Bitmap, val text: String?)

    /** Calls [onPage] for each page so large PDFs never sit in memory all at once. Returns the page count. */
    suspend fun import(uri: Uri, maxSide: Int = 2000, onPage: suspend (index: Int, page: ImportedPage) -> Unit): Int {
        val tmp = File(context.cacheDir, "import-${System.nanoTime()}.pdf")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: throw ImportException("Couldn't open that file.")
            val header = tmp.inputStream().use { s -> ByteArray(5).also { s.read(it) } }
            if (!String(header, Charsets.US_ASCII).startsWith("%PDF")) throw ImportException("That file isn't a valid PDF.")

            val texts: List<String?> = extractTexts(tmp)
            val pfd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: SecurityException) {
                pfd.close(); throw ImportException("This PDF is password-protected. Remove the password, then import it again.")
            } catch (e: Exception) {
                pfd.close(); throw ImportException("This PDF is damaged or can't be read.")
            }
            renderer.use { r ->
                if (r.pageCount == 0) throw ImportException("This PDF has no pages.")
                for (i in 0 until r.pageCount) {
                    r.openPage(i).use { page ->
                        val scale = maxSide.toFloat() / max(page.width, page.height)
                        val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        onPage(i, ImportedPage(bmp, texts.getOrNull(i)))
                    }
                }
                return r.pageCount
            }
        } finally {
            tmp.delete()
        }
    }

    /** Uses the embedded text layer when present; returns null per page when there is none. */
    private fun extractTexts(file: File): List<String?> = runCatching {
        PDDocument.load(file).use { doc ->
            if (doc.isEncrypted) return@use emptyList<String?>()
            val stripper = PDFTextStripper()
            (1..doc.numberOfPages).map { n ->
                stripper.startPage = n; stripper.endPage = n
                stripper.getText(doc).trim().takeIf { it.count { c -> c.isLetterOrDigit() } >= 3 }
            }
        }
    }.getOrDefault(emptyList())
}
