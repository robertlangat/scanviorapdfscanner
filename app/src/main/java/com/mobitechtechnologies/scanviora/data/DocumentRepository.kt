package com.mobitechtechnologies.scanviora.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.mobitechtechnologies.scanviora.core.FilterPreset
import com.mobitechtechnologies.scanviora.core.OcrLine
import com.mobitechtechnologies.scanviora.core.Quad
import com.mobitechtechnologies.scanviora.core.SearchQuery
import com.mobitechtechnologies.scanviora.core.Watermark
import com.mobitechtechnologies.scanviora.data.db.AppDatabase
import com.mobitechtechnologies.scanviora.data.db.DocStatus
import com.mobitechtechnologies.scanviora.data.db.DocumentEntity
import com.mobitechtechnologies.scanviora.data.db.DocumentSummary
import com.mobitechtechnologies.scanviora.data.db.FolderEntity
import com.mobitechtechnologies.scanviora.data.db.PageEntity
import com.mobitechtechnologies.scanviora.data.db.SearchEntry
import com.mobitechtechnologies.scanviora.data.db.TagEntity
import com.mobitechtechnologies.scanviora.editing.AnnotationCodec
import com.mobitechtechnologies.scanviora.export.ExportPage
import com.mobitechtechnologies.scanviora.export.PdfImporter
import com.mobitechtechnologies.scanviora.imaging.ImageOps
import com.mobitechtechnologies.scanviora.ocr.OcrEngine
import com.mobitechtechnologies.scanviora.security.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date
import javax.crypto.SecretKey

enum class SortOrder(val label: String) { DATE_DESC("Newest"), DATE_ASC("Oldest"), NAME_ASC("Name A–Z"), NAME_DESC("Name Z–A") }

data class SearchResult(val summary: DocumentSummary, val pageIndex: Int, val snippet: String)

data class ImportReport(val added: Int, val errors: List<String>)

class DocumentRepository(
    private val context: Context,
    private val db: AppDatabase,
    val files: FileStore,
    private val ocr: OcrEngine,
) {
    private val docs = db.documents()
    private val pages = db.pages()
    private val tagsDao = db.tags()
    private val searchDao = db.search()
    private val processLock = Mutex()
    private val ocrLock = Mutex()

    // ---- Locked-document sessions (decrypted copies live in cache only while unlocked) ----
    private class Session(val key: SecretKey, val texts: Map<Long, PageSecrets>)
    data class PageSecrets(val ocrText: String?, val ocrLinesJson: String?, val editsJson: String?)
    private val sessions = java.util.concurrent.ConcurrentHashMap<Long, Session>()
    private val _unlockedDocs = MutableStateFlow<Set<Long>>(emptySet())
    val unlockedDocs: StateFlow<Set<Long>> = _unlockedDocs

    // ---------------- Library ----------------
    fun observeLibrary(): Flow<List<DocumentSummary>> = docs.observeLibrary()
    fun observeFolders(): Flow<List<FolderEntity>> = db.folders().observeAll()
    fun observeTags(): Flow<List<TagEntity>> = tagsDao.observeAll()
    fun observeDraft(): Flow<DocumentEntity?> = docs.observeDraft()
    fun observeDocument(id: Long): Flow<DocumentEntity?> = docs.observe(id)
    fun observePages(docId: Long): Flow<List<PageEntity>> = pages.observeForDocument(docId)
    fun observePage(pageId: Long): Flow<PageEntity?> = pages.observe(pageId)
    suspend fun getDocument(id: Long) = docs.get(id)
    suspend fun getPages(docId: Long) = pages.forDocument(docId)
    suspend fun tagsFor(docId: Long) = tagsDao.forDocument(docId).map { it.name }

    suspend fun createFolder(name: String) = db.folders().insert(FolderEntity(name = name.trim()))
    suspend fun deleteFolder(id: Long) = db.folders().delete(id)

    suspend fun rename(docId: Long, title: String) = mutateDoc(docId) { it.copy(title = title.trim().ifEmpty { it.title }) }.also { reindex(docId) }
    suspend fun toggleFavorite(docId: Long) = mutateDoc(docId) { it.copy(favorite = !it.favorite) }
    suspend fun moveToFolder(docId: Long, folderId: Long?) = mutateDoc(docId) { it.copy(folderId = folderId) }
    suspend fun setTags(docId: Long, names: List<String>) { tagsDao.setTags(docId, names); touch(docId); reindex(docId) }
    suspend fun setWatermark(docId: Long, text: String?, opacity: Float) =
        mutateDoc(docId) { it.copy(watermarkText = text?.trim()?.ifEmpty { null }, watermarkOpacity = opacity) }

    suspend fun deleteDocument(docId: Long) = withContext(Dispatchers.IO) {
        searchDao.deleteForDoc(docId.toString()); docs.delete(docId); files.deleteDoc(docId); lockSession(docId)
    }

    private suspend fun mutateDoc(docId: Long, f: (DocumentEntity) -> DocumentEntity) {
        val d = docs.get(docId) ?: return
        docs.update(f(d).copy(updatedAt = System.currentTimeMillis()))
    }
    private suspend fun touch(docId: Long) = mutateDoc(docId) { it }

    // ---------------- Drafts / capture ----------------
    suspend fun createDraft(): Long = docs.insert(
        DocumentEntity(title = "Scan " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date()))
    )

    /** Adds a camera capture to the draft; the file is moved into app-private storage. */
    suspend fun addCapture(docId: Long, capture: File): Long = withContext(Dispatchers.Default) {
        val bmp = ImageOps.decodeFileNormalized(capture)
        capture.delete()
        addBitmapPage(docId, bmp, detect = true, text = null)
    }

    suspend fun importImages(docId: Long, uris: List<Uri>): ImportReport = withContext(Dispatchers.Default) {
        var added = 0; val errors = mutableListOf<String>()
        for (u in uris) {
            try {
                addBitmapPage(docId, ImageOps.decodeNormalized(context.contentResolver, u), detect = true, text = null); added++
            } catch (e: Throwable) {
                errors += (u.lastPathSegment ?: "image") + ": " + (if (e is OutOfMemoryError) "image too large" else e.message ?: "couldn't be read")
            }
        }
        ImportReport(added, errors)
    }

    suspend fun importPdf(docId: Long, uri: Uri): ImportReport = withContext(Dispatchers.Default) {
        var added = 0
        try {
            PdfImporter(context).import(uri) { _, page ->
                addBitmapPage(docId, page.bitmap, detect = false, text = page.text); added++
            }
            ImportReport(added, emptyList())
        } catch (e: PdfImporter.ImportException) {
            ImportReport(added, listOf(e.message ?: "Couldn't import PDF"))
        } catch (e: Throwable) {
            ImportReport(added, listOf("This PDF is damaged or can't be read."))
        }
    }

    private suspend fun addBitmapPage(docId: Long, bmp: Bitmap, detect: Boolean, text: String?): Long {
        val (orig, proc, thumb) = files.newPageFiles(docId)
        ImageOps.saveJpeg(bmp, orig, 92)
        val quad = if (detect) ImageOps.detectQuad(bmp) else null
        val filter = if (text != null) FilterPreset.ORIGINAL else FilterPreset.ENHANCED_COLOR
        renderProcessed(bmp, quad ?: Quad.FULL, 0, filter, 0f, 1f, proc, thumb)
        bmp.recycle()
        val id = pages.insert(
            PageEntity(
                documentId = docId, position = pages.nextPosition(docId),
                originalFile = files.relative(orig), processedFile = files.relative(proc), thumbFile = files.relative(thumb),
                quad = quad?.serialize(), filter = filter.name,
                ocrText = text, ocrSource = if (text != null) "pdf-text" else null,
            )
        )
        touch(docId)
        return id
    }

    private fun renderProcessed(original: Bitmap, quad: Quad, rotation: Int, filter: FilterPreset, b: Float, c: Float, proc: File, thumb: File) {
        val out = ImageOps.render(original, quad, rotation, filter, b, c)
        ImageOps.saveJpeg(out, proc, 90)
        val t = ImageOps.scaleDown(out, ImageOps.THUMB_MAX)
        ImageOps.saveJpeg(t, thumb, 80)
        if (t !== out) t.recycle()
        out.recycle()
    }

    /** Re-renders a page from its preserved original with new crop/filter settings. Clears stale OCR. */
    suspend fun updateAdjustments(pageId: Long, quad: Quad, filter: FilterPreset, brightness: Float, contrast: Float) =
        withContext(Dispatchers.Default) {
            processLock.withLock {
                val p = pages.get(pageId) ?: return@withLock
                val orig = ImageOps.decodeFile(files.resolve(p.originalFile)) ?: return@withLock
                renderProcessed(orig, quad, p.rotation, filter, brightness, contrast, files.resolve(p.processedFile), files.resolve(p.thumbFile))
                orig.recycle()
                val keepText = p.ocrSource == "pdf-text" || p.ocrSource == "user"
                pages.update(
                    p.copy(
                        quad = if (quad.isFullFrame()) null else quad.serialize(), filter = filter.name, brightness = brightness, contrast = contrast,
                        ocrText = if (keepText) p.ocrText else null, ocrLinesJson = if (keepText) p.ocrLinesJson else null,
                        ocrSource = if (keepText) p.ocrSource else null, updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }

    suspend fun rotatePage(pageId: Long, delta: Int) = withContext(Dispatchers.Default) {
        processLock.withLock {
            val p = pages.get(pageId) ?: return@withLock
            val rot = ((p.rotation + delta) % 360 + 360) % 360
            val orig = ImageOps.decodeFile(files.resolve(p.originalFile)) ?: return@withLock
            renderProcessed(orig, Quad.parse(p.quad) ?: Quad.FULL, rot, FilterPreset.fromName(p.filter), p.brightness, p.contrast, files.resolve(p.processedFile), files.resolve(p.thumbFile))
            orig.recycle()
            val keepText = p.ocrSource == "pdf-text" || p.ocrSource == "user"
            // Normalized annotation coordinates no longer match a rotated page, so they are cleared.
            pages.update(p.copy(rotation = rot, editsJson = null, ocrLinesJson = if (keepText) p.ocrLinesJson else null,
                ocrText = if (keepText) p.ocrText else null, ocrSource = if (keepText) p.ocrSource else null, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun retakePage(pageId: Long, capture: File) = withContext(Dispatchers.Default) {
        processLock.withLock {
            val p = pages.get(pageId) ?: return@withLock
            val bmp = ImageOps.decodeFileNormalized(capture); capture.delete()
            ImageOps.saveJpeg(bmp, files.resolve(p.originalFile), 92)
            val quad = ImageOps.detectQuad(bmp)
            renderProcessed(bmp, quad ?: Quad.FULL, 0, FilterPreset.ENHANCED_COLOR, 0f, 1f, files.resolve(p.processedFile), files.resolve(p.thumbFile))
            bmp.recycle()
            pages.update(p.copy(quad = quad?.serialize(), filter = FilterPreset.ENHANCED_COLOR.name, brightness = 0f, contrast = 1f, rotation = 0,
                ocrText = null, ocrLinesJson = null, ocrSource = null, editsJson = null, updatedAt = System.currentTimeMillis()))
        }
    }

    suspend fun deletePage(pageId: Long) {
        val p = pages.get(pageId) ?: return
        pages.delete(pageId)
        listOf(p.originalFile, p.processedFile, p.thumbFile).forEach { files.resolve(it).delete() }
        renumber(p.documentId)
        reindex(p.documentId)
    }

    suspend fun movePage(docId: Long, from: Int, to: Int) {
        val list = pages.forDocument(docId).toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val item = list.removeAt(from); list.add(to, item)
        pages.updateAll(list.mapIndexed { i, p -> p.copy(position = i) })
        touch(docId)
        reindex(docId)
    }

    private suspend fun renumber(docId: Long) {
        pages.updateAll(pages.forDocument(docId).mapIndexed { i, p -> p.copy(position = i) })
    }

    /** Finalizes a draft: it appears in the library and gets OCR'd and indexed. */
    suspend fun saveDraft(docId: Long, title: String) {
        mutateDoc(docId) { it.copy(status = DocStatus.SAVED, title = title.trim().ifEmpty { it.title }) }
        reindex(docId)
    }

    suspend fun discardDraft(docId: Long) = deleteDocument(docId)

    suspend fun discardDraftIfEmpty(docId: Long) {
        val d = docs.get(docId) ?: return
        if (d.status == DocStatus.DRAFT && pages.forDocument(docId).isEmpty()) deleteDocument(docId)
    }

    // ---------------- OCR & search ----------------
    /** Runs OCR on every page without text. Returns number of pages recognized. */
    suspend fun runOcr(docId: Long, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Int =
        ocrLock.withLock { runOcrLocked(docId, onProgress) }

    private suspend fun runOcrLocked(docId: Long, onProgress: (done: Int, total: Int) -> Unit): Int {
        val doc = docs.get(docId) ?: return 0
        if (doc.locked) return 0
        val todo = pages.forDocument(docId).filter { it.ocrText == null }
        var n = 0
        todo.forEachIndexed { i, p ->
            onProgress(i, todo.size)
            val bmp = withContext(Dispatchers.IO) { ImageOps.decodeFile(files.resolve(p.processedFile)) } ?: return@forEachIndexed
            val r = runCatching { ocr.recognize(bmp) }.getOrNull()
            bmp.recycle()
            if (r != null) {
                val fresh = pages.get(p.id) ?: return@forEachIndexed
                pages.update(fresh.copy(ocrText = r.text, ocrLinesJson = OcrEngine.linesToJson(r.lines), ocrSource = "mlkit"))
                n++
            }
        }
        onProgress(todo.size, todo.size)
        reindex(docId)
        return n
    }

    suspend fun updateOcrText(pageId: Long, text: String) {
        val p = pages.get(pageId) ?: return
        // A user correction keeps the line boxes only if line count still matches; otherwise text is laid out evenly on export.
        val oldLines = OcrEngine.linesFromJson(p.ocrLinesJson)
        val newLines = text.lines().filter { it.isNotBlank() }
        val lines = if (oldLines.size == newLines.size) oldLines.zip(newLines).map { (o, t) -> o.copy(text = t) } else emptyList()
        pages.update(p.copy(ocrText = text, ocrLinesJson = if (lines.isEmpty()) null else OcrEngine.linesToJson(lines), ocrSource = "user"))
        reindex(p.documentId)
    }

    suspend fun reindex(docId: Long) {
        val d = docs.get(docId)
        if (d == null || d.locked || d.status != DocStatus.SAVED) { searchDao.deleteForDoc(docId.toString()); return }
        val tagStr = tagsFor(docId).joinToString(" ")
        val entries = mutableListOf(SearchEntry(documentId = docId.toString(), pageIndex = "-1", title = d.title, tags = tagStr, body = ""))
        pages.forDocument(docId).forEachIndexed { i, p ->
            if (!p.ocrText.isNullOrBlank()) entries += SearchEntry(documentId = docId.toString(), pageIndex = i.toString(), title = "", tags = "", body = p.ocrText)
        }
        searchDao.replaceForDoc(docId.toString(), entries)
    }

    suspend fun reindexAll() { searchDao.clear(); docs.allSaved().forEach { reindex(it.id) } }

    suspend fun search(query: String, library: List<DocumentSummary>): List<SearchResult> {
        val match = SearchQuery.toFtsMatch(query) ?: return emptyList()
        val rows = runCatching { searchDao.search(match) }.getOrDefault(emptyList())
        val byId = library.associateBy { it.doc.id }
        // Group by document; prefer a page hit (with text snippet) over a title hit.
        return rows.groupBy { it.documentId }.mapNotNull { (id, hits) ->
            val summary = byId[id.toLongOrNull()] ?: return@mapNotNull null
            if (summary.doc.locked) return@mapNotNull null
            val best = hits.firstOrNull { it.pageIndex != "-1" } ?: hits.first()
            val idx = best.pageIndex.toIntOrNull() ?: -1
            SearchResult(summary, idx.coerceAtLeast(0), if (idx < 0) "Title or tag match" else best.snippet)
        }
    }

    // ---------------- File resolution (respects locks) ----------------
    fun processedFile(doc: DocumentEntity, p: PageEntity): File? = when {
        !doc.locked -> files.resolve(p.processedFile)
        sessions.containsKey(doc.id) -> File(files.unlockedRoot, p.processedFile)
        else -> null
    }

    fun thumbFile(doc: DocumentEntity, p: PageEntity): File? = when {
        !doc.locked -> files.resolve(p.thumbFile)
        sessions.containsKey(doc.id) -> File(files.unlockedRoot, p.thumbFile)
        else -> null
    }

    fun secretsFor(doc: DocumentEntity, p: PageEntity): PageSecrets =
        if (!doc.locked) PageSecrets(p.ocrText, p.ocrLinesJson, p.editsJson)
        else sessions[doc.id]?.texts?.get(p.id) ?: PageSecrets(null, null, null)

    suspend fun exportPages(docId: Long, indices: List<Int>): List<ExportPage> {
        val d = docs.get(docId) ?: return emptyList()
        val all = pages.forDocument(docId)
        return indices.mapNotNull { i ->
            val p = all.getOrNull(i) ?: return@mapNotNull null
            val f = processedFile(d, p) ?: return@mapNotNull null
            val s = secretsFor(d, p)
            ExportPage(i + 1, f, s.ocrText, OcrEngine.linesFromJson(s.ocrLinesJson), AnnotationCodec.decode(s.editsJson))
        }
    }

    fun watermarkOf(d: DocumentEntity): Watermark? = d.watermarkText?.let { Watermark(it, d.watermarkOpacity) }

    suspend fun updateEdits(pageId: Long, json: String?) {
        val p = pages.get(pageId) ?: return
        pages.update(p.copy(editsJson = json, updatedAt = System.currentTimeMillis()))
        touch(p.documentId)
    }

    // ---------------- Per-document password lock ----------------
    /** Encrypts page images and text, removes the document from search, and wipes plaintext. */
    suspend fun lockDocument(docId: Long, password: CharArray): Boolean = withContext(Dispatchers.IO) {
        val d = docs.get(docId) ?: return@withContext false
        if (d.locked || d.status != DocStatus.SAVED) return@withContext false
        val salt = Crypto.newSalt()
        val key = Crypto.deriveKey(password, salt)
        for (p in pages.forDocument(docId)) {
            for (rel in listOf(p.originalFile, p.processedFile, p.thumbFile)) {
                val f = files.resolve(rel)
                if (f.exists()) { Crypto.encryptFile(key, f, File(f.path + ".enc")); f.delete() }
            }
            val secret = JSONObject().put("t", p.ocrText ?: JSONObject.NULL).put("l", p.ocrLinesJson ?: JSONObject.NULL).put("e", p.editsJson ?: JSONObject.NULL)
            files.resolve(p.originalFile + ".txt.enc").writeBytes(Crypto.encrypt(key, secret.toString().toByteArray()))
            pages.update(p.copy(ocrText = null, ocrLinesJson = null, editsJson = null))
        }
        docs.update(d.copy(locked = true, lockSalt = Crypto.b64(salt), lockVerifier = Crypto.makeVerifier(key), updatedAt = System.currentTimeMillis()))
        searchDao.deleteForDoc(docId.toString())
        true
    }

    private fun keyFor(d: DocumentEntity, password: CharArray): SecretKey? {
        val salt = d.lockSalt ?: return null; val verifier = d.lockVerifier ?: return null
        val key = Crypto.deriveKey(password, Crypto.unb64(salt))
        return if (Crypto.checkVerifier(key, verifier)) key else null
    }

    private fun readSecrets(key: SecretKey, p: PageEntity): PageSecrets {
        val f = files.resolve(p.originalFile + ".txt.enc")
        if (!f.exists()) return PageSecrets(null, null, null)
        val o = JSONObject(String(Crypto.decrypt(key, f.readBytes())))
        fun s(k: String) = if (o.isNull(k)) null else o.getString(k)
        return PageSecrets(s("t"), s("l"), s("e"))
    }

    /** Opens a locked document for viewing/export: decrypted copies go to the cache until [lockSession]. */
    suspend fun openLocked(docId: Long, password: CharArray): Boolean = withContext(Dispatchers.IO) {
        val d = docs.get(docId) ?: return@withContext false
        val key = keyFor(d, password) ?: return@withContext false
        val secrets = mutableMapOf<Long, PageSecrets>()
        for (p in pages.forDocument(docId)) {
            for (rel in listOf(p.processedFile, p.thumbFile)) {
                val enc = File(files.resolve(rel).path + ".enc")
                if (enc.exists()) Crypto.decryptFile(key, enc, File(files.unlockedRoot, rel).apply { parentFile?.mkdirs() })
            }
            secrets[p.id] = readSecrets(key, p)
        }
        sessions[docId] = Session(key, secrets)
        _unlockedDocs.value = sessions.keys.toSet()
        true
    }

    /** Permanently removes the password: restores plaintext files, text and search indexing. */
    suspend fun removeLock(docId: Long, password: CharArray): Boolean = withContext(Dispatchers.IO) {
        val d = docs.get(docId) ?: return@withContext false
        val key = keyFor(d, password) ?: return@withContext false
        for (p in pages.forDocument(docId)) {
            for (rel in listOf(p.originalFile, p.processedFile, p.thumbFile)) {
                val enc = File(files.resolve(rel).path + ".enc")
                if (enc.exists()) { Crypto.decryptFile(key, enc, files.resolve(rel)); enc.delete() }
            }
            val s = readSecrets(key, p)
            files.resolve(p.originalFile + ".txt.enc").delete()
            pages.update(p.copy(ocrText = s.ocrText, ocrLinesJson = s.ocrLinesJson, editsJson = s.editsJson))
        }
        docs.update(d.copy(locked = false, lockSalt = null, lockVerifier = null, updatedAt = System.currentTimeMillis()))
        lockSession(docId)
        reindex(docId)
        true
    }

    fun lockSession(docId: Long) {
        sessions.remove(docId)
        java.io.File(files.unlockedRoot, docId.toString()).deleteRecursively()
        _unlockedDocs.value = sessions.keys.toSet()
    }

    fun lockAllSessions() {
        sessions.clear(); files.clearUnlocked(); _unlockedDocs.value = emptySet()
    }

    @Suppress("unused")
    private fun linesOf(json: String?): List<OcrLine> = OcrEngine.linesFromJson(json)
}
