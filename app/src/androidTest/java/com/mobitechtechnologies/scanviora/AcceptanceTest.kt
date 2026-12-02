package com.mobitechtechnologies.scanviora

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mobitechtechnologies.scanviora.data.DocumentRepository
import com.mobitechtechnologies.scanviora.data.db.DocStatus
import com.mobitechtechnologies.scanviora.export.ExportFormat
import com.mobitechtechnologies.scanviora.export.ExportQuality
import com.mobitechtechnologies.scanviora.export.ExportRequest
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

/**
 * End-to-end acceptance flow on a device/emulator, using the real Room DB,
 * ML Kit OCR and PDFBox. Pages are synthetic "photos" of printed text so the
 * test is deterministic; the camera path is covered by the manual checklist.
 */
@RunWith(AndroidJUnit4::class)
class AcceptanceTest {
    private lateinit var app: ScanvioraApp
    private lateinit var repo: DocumentRepository

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        repo = app.container.repository
    }

    private fun page(lines: List<String>): File {
        val bmp = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp); cv.drawColor(Color.WHITE)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 44f }
        lines.forEachIndexed { i, l -> cv.drawText(l, 90f, 250f + i * 110f, p) }
        check(lines.all { p.measureText(it) < bmp.width - 180 }) { "test text wider than page" }
        val f = app.container.files.newCaptureFile()
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        return f
    }

    private fun pdfPageTexts(file: File, password: String? = null): List<String> =
        (if (password == null) PDDocument.load(file) else PDDocument.load(file, password)).use { doc ->
            val s = PDFTextStripper()
            (1..doc.numberOfPages).map { n -> s.startPage = n; s.endPage = n; s.getText(doc) }
        }

    @Test fun scanThreePagesReorderSearchAndExportSearchablePdf() = runBlocking {
        val id = repo.createDraft()
        repo.addCapture(id, page(listOf("ALPHA FIRST PAGE", "Receipt number 1001")))
        repo.addCapture(id, page(listOf("BRAVO SECOND PAGE", "Quarterly invoice from Lakeside Supplies")))
        repo.addCapture(id, page(listOf("CHARLIE THIRD PAGE", "Signed certificate")))
        // Reorder: move the first page to the end -> BRAVO, CHARLIE, ALPHA
        repo.movePage(id, 0, 2)
        repo.saveDraft(id, "Acceptance doc")
        assertEquals(3, repo.runOcr(id))

        // "Reopen": read back from the database, as after an app restart
        val doc = repo.getDocument(id)!!
        assertEquals(DocStatus.SAVED, doc.status)
        val pages = repo.getPages(id)
        assertTrue(pages[0].ocrText!!.contains("BRAVO", ignoreCase = true))
        assertTrue(pages[2].ocrText!!.contains("ALPHA", ignoreCase = true))

        // Search by a phrase from the OCR text, landing on the right page
        val lib = repo.observeLibrary().first()
        val hits = repo.search("lakeside supplies", lib)
        assertEquals("OCR page1=<${pages[0].ocrText?.replace('\n', '|')}> lib=${lib.map { it.doc.id }} hits=$hits", 1, hits.size)
        assertEquals(id, hits.single().summary.doc.id)
        assertEquals(0, hits.single().pageIndex)

        // Searchable PDF in the new page order with a real text layer
        val result = app.container.exporter.export(
            ExportRequest("Acceptance doc", "acceptance", ExportFormat.SEARCHABLE_PDF, ExportQuality.STANDARD, repo.exportPages(id, listOf(0, 1, 2)), null)
        )
        val texts = pdfPageTexts(result.saveFile)
        assertEquals(3, texts.size)
        assertTrue(texts[0], texts[0].contains("BRAVO", true))
        assertTrue(texts[1], texts[1].contains("CHARLIE", true))
        assertTrue(texts[2], texts[2].contains("ALPHA", true))
        repo.deleteDocument(id)
    }

    @Test fun jpgDocxTxtExportsAreValid() = runBlocking {
        val id = repo.createDraft()
        repo.addCapture(id, page(listOf("DELTA PAGE")))
        repo.addCapture(id, page(listOf("ECHO PAGE")))
        repo.saveDraft(id, "Formats")
        repo.runOcr(id)
        val pages = repo.exportPages(id, listOf(0, 1))
        val ex = app.container.exporter

        val jpg = ex.export(ExportRequest("Formats", "f", ExportFormat.JPG, ExportQuality.SMALL, pages, null))
        assertEquals(2, jpg.files.size)
        jpg.files.forEach { assertNotNull(android.graphics.BitmapFactory.decodeFile(it.path)) }

        val docx = ex.export(ExportRequest("Formats", "f", ExportFormat.DOCX, ExportQuality.STANDARD, pages, null))
        ZipFile(docx.saveFile).use { z ->
            val xml = z.getInputStream(z.getEntry("word/document.xml")).readBytes().toString(Charsets.UTF_8)
            assertTrue(xml.indexOf("DELTA", ignoreCase = true) in 0 until xml.indexOf("ECHO", ignoreCase = true))
        }

        val txt = ex.export(ExportRequest("Formats", "f", ExportFormat.TXT, ExportQuality.STANDARD, pages, null))
        val t = txt.saveFile.readText()
        assertTrue(t.indexOf("DELTA", ignoreCase = true) in 0 until t.indexOf("ECHO", ignoreCase = true))
        repo.deleteDocument(id)
    }

    @Test fun passwordProtectedPdfRequiresPassword() = runBlocking {
        val id = repo.createDraft()
        repo.addCapture(id, page(listOf("FOXTROT SECRET")))
        repo.saveDraft(id, "Secret")
        val r = app.container.exporter.export(
            ExportRequest("Secret", "secret", ExportFormat.SEARCHABLE_PDF, ExportQuality.STANDARD, repo.exportPages(id, listOf(0)), null, pdfPassword = "s3cret!")
        )
        try { PDDocument.load(r.saveFile).close(); fail("Opened without password") } catch (_: InvalidPasswordException) { }
        PDDocument.load(r.saveFile, "s3cret!").use { assertTrue(it.isEncrypted) }
        repo.deleteDocument(id)
    }

    @Test fun corruptImportsAreRejectedGracefully() = runBlocking {
        val id = repo.createDraft()
        val badPdf = File(app.cacheDir, "bad.pdf").apply { writeText("%PDF-1.4 this is not really a pdf") }
        val notPdf = File(app.cacheDir, "fake.pdf").apply { writeText("hello") }
        val badImg = File(app.cacheDir, "bad.jpg").apply { writeBytes(ByteArray(100) { 7 }) }
        assertFalse(repo.importPdf(id, Uri.fromFile(badPdf)).errors.isEmpty())
        assertFalse(repo.importPdf(id, Uri.fromFile(notPdf)).errors.isEmpty())
        val ir = repo.importImages(id, listOf(Uri.fromFile(badImg)))
        assertEquals(0, ir.added); assertEquals(1, ir.errors.size)
        repo.discardDraft(id)
    }

    @Test fun interruptedScanDraftSurvivesRestart() = runBlocking {
        val id = repo.createDraft()
        repo.addCapture(id, page(listOf("GOLF")))
        repo.addCapture(id, page(listOf("HOTEL")))
        // Simulate process death: a fresh repository over the same database and files.
        val c = app.container
        val fresh = DocumentRepository(app, c.db, c.files, c.ocr)
        val draft = fresh.observeDraft().first()
        assertEquals(id, draft?.id)
        assertEquals(2, fresh.getPages(id).size)
        fresh.discardDraft(id)
    }

    @Test fun lockedDocumentsAreHiddenFromSearchAndRestoredOnUnlock() = runBlocking {
        val id = repo.createDraft()
        repo.addCapture(id, page(listOf("INDIA ZULU MARKER")))
        repo.saveDraft(id, "Lockable")
        repo.runOcr(id)
        assertEquals(1, repo.search("zulu marker", repo.observeLibrary().first()).size)
        assertTrue(repo.lockDocument(id, "pw1234".toCharArray()))
        assertTrue(repo.search("zulu marker", repo.observeLibrary().first()).isEmpty())
        val p = repo.getPages(id).single()
        assertFalse(app.container.files.resolve(p.processedFile).exists())
        assertEquals(null, p.ocrText)
        assertFalse(repo.openLocked(id, "wrong".toCharArray()))
        assertTrue(repo.removeLock(id, "pw1234".toCharArray()))
        assertEquals(1, repo.search("zulu marker", repo.observeLibrary().first()).size)
        repo.deleteDocument(id)
    }
}
