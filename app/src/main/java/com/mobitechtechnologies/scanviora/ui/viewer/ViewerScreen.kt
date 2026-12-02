@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.viewer

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.StickyNote2
import androidx.compose.material.icons.filled.TextSnippet
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.core.Annotation
import com.mobitechtechnologies.scanviora.core.EditHistory
import com.mobitechtechnologies.scanviora.core.PageEdits
import com.mobitechtechnologies.scanviora.core.Pt
import com.mobitechtechnologies.scanviora.core.Watermark
import com.mobitechtechnologies.scanviora.data.db.DocumentEntity
import com.mobitechtechnologies.scanviora.data.db.PageEntity
import com.mobitechtechnologies.scanviora.editing.AnnotationCodec
import com.mobitechtechnologies.scanviora.editing.AnnotationRenderer
import com.mobitechtechnologies.scanviora.imaging.ImageOps
import com.mobitechtechnologies.scanviora.ui.common.FileImage
import com.mobitechtechnologies.scanviora.ui.common.TextPromptDialog
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

private enum class Tool { HIGHLIGHT, DRAW, NOTE }

@Composable
fun ViewerScreen(
    docId: Long, initialPage: Int, openOcr: (Int) -> Unit, openExport: () -> Unit, openReview: () -> Unit,
    editPage: (Long) -> Unit, onBack: () -> Unit,
) {
    val c = appContainer()
    val repo = c.repository
    val scope = rememberCoroutineScope()
    val doc by remember(docId) { repo.observeDocument(docId) }.collectAsState(null)
    val pages by remember(docId) { repo.observePages(docId) }.collectAsState(emptyList())
    val unlocked by repo.unlockedDocs.collectAsState()
    val pager = rememberPagerState(initialPage = initialPage) { pages.size }
    val strip = rememberLazyListState()
    var menu by remember { mutableStateOf(false) }
    var watermarkDialog by remember { mutableStateOf(false) }

    // Editing state: one history per editing session on the current page.
    var editing by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf(Tool.HIGHLIGHT) }
    var history by remember { mutableStateOf<EditHistory<PageEdits>?>(null) }
    var edits by remember { mutableStateOf(PageEdits()) }
    var pendingNote by remember { mutableStateOf<Pt?>(null) }

    val d = doc
    val lockedClosed = d != null && d.locked && d.id !in unlocked
    // Re-lock when the user leaves a locked document (not when going forward to Text/Export).
    fun leave() { if (doc?.locked == true) repo.lockSession(docId); onBack() }
    BackHandler { if (editing) { editing = false; history = null } else leave() }
    LaunchedEffect(pager.currentPage) { if (pages.isNotEmpty()) strip.animateScrollToItem(pager.currentPage.coerceAtMost(pages.lastIndex)) }
    LaunchedEffect(lockedClosed) { if (lockedClosed) onBack() }
    // Pages re-cropped, rotated or retaken lose their text; recognize them again in the background.
    val missingText = pages.count { it.ocrText == null }
    LaunchedEffect(missingText, d?.locked, d?.status) {
        val dd = d ?: return@LaunchedEffect
        if (missingText > 0 && !dd.locked && dd.status == com.mobitechtechnologies.scanviora.data.db.DocStatus.SAVED &&
            c.settings.settings.first().autoOcr) c.appScope.launch { repo.runOcr(docId) }
    }

    val current: PageEntity? = pages.getOrNull(pager.currentPage)

    fun startEditing() {
        val p = current ?: return
        val start = AnnotationCodec.decode(p.editsJson)
        history = EditHistory(start); edits = start; editing = true
    }
    fun finishEditing(save: Boolean) {
        val p = current
        if (save && p != null) scope.launch { repo.updateEdits(p.id, AnnotationCodec.encode(edits)) }
        editing = false; history = null
    }
    fun push(next: PageEdits) { history?.push(next); edits = next }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(d?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { if (editing) finishEditing(false) else leave() }) {
                        Icon(if (editing) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    if (editing) {
                        IconButton(onClick = { history?.let { edits = it.undo() } }, enabled = edits.let { history?.canUndo == true }) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                        IconButton(onClick = { history?.let { edits = it.redo() } }, enabled = edits.let { history?.canRedo == true }) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                        IconButton(onClick = { finishEditing(true) }) { Icon(Icons.Filled.Check, "Save edits") }
                    } else {
                        IconButton(onClick = { openOcr(pager.currentPage) }) { Icon(Icons.Filled.TextSnippet, "Recognized text") }
                        IconButton(onClick = openExport) { Icon(Icons.Filled.IosShare, "Export, share or print") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                val canEdit = d?.locked == false
                                DropdownMenuItem(text = { Text("Annotate page") }, enabled = canEdit, onClick = { menu = false; startEditing() })
                                DropdownMenuItem(text = { Text("Crop & enhance page") }, enabled = canEdit, onClick = { menu = false; current?.let { editPage(it.id) } })
                                DropdownMenuItem(text = { Text("Reorder / add pages") }, enabled = canEdit, onClick = { menu = false; openReview() })
                                DropdownMenuItem(text = { Text("Watermark") }, enabled = canEdit, onClick = { menu = false; watermarkDialog = true })
                                DropdownMenuItem(text = { Text("Run OCR again on this page") }, enabled = canEdit, onClick = {
                                    menu = false
                                    current?.let { p -> scope.launch { c.db.pages().update(p.copy(ocrText = null, ocrLinesJson = null, ocrSource = null)); repo.runOcr(docId) } }
                                })
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (editing) BottomAppBar {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ToolButton(Icons.Filled.BorderColor, "Highlight", tool == Tool.HIGHLIGHT) { tool = Tool.HIGHLIGHT }
                    ToolButton(Icons.Filled.Draw, "Draw", tool == Tool.DRAW) { tool = Tool.DRAW }
                    ToolButton(Icons.Filled.StickyNote2, "Note", tool == Tool.NOTE) { tool = Tool.NOTE }
                }
            } else if (pages.size > 1) {
                LazyRow(state = strip, contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
                        val selected = i == pager.currentPage
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            FileImage(
                                d?.let { repo.thumbFile(it, p) },
                                Modifier.size(52.dp, 68.dp)
                                    .border(if (selected) 2.dp else 0.dp, MaterialTheme.colorScheme.secondary)
                                    .clickable { scope.launch { pager.animateScrollToPage(i) } },
                                version = p.updatedAt, contentScale = ContentScale.Crop,
                            )
                            Text("${i + 1}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        },
    ) { pad ->
        if (d == null) return@Scaffold
        HorizontalPager(pager, Modifier.padding(pad).fillMaxSize(), userScrollEnabled = !editing, key = { pages.getOrNull(it)?.id ?: it }) { index ->
            val p = pages.getOrNull(index) ?: return@HorizontalPager
            val pageEdits = if (editing && index == pager.currentPage) edits else AnnotationCodec.decode(repo.secretsFor(d, p).editsJson)
            PageCanvas(
                file = repo.processedFile(d, p), version = p.updatedAt, edits = pageEdits, watermark = repo.watermarkOf(d),
                tool = if (editing && index == pager.currentPage) tool else null,
                onAdd = { push(edits.plus(it)) },
                onNoteAt = { pendingNote = it },
                hasText = !repo.secretsFor(d, p).ocrText.isNullOrBlank(),
            )
        }
    }

    pendingNote?.let { at ->
        TextPromptDialog("Add note", "", "Note text", confirm = "Add", onDismiss = { pendingNote = null }) {
            push(edits.plus(Annotation.Note(at.x, at.y, it))); pendingNote = null
        }
    }
    if (watermarkDialog && d != null) WatermarkDialog(d, onDismiss = { watermarkDialog = false }) { text, opacity ->
        scope.launch { repo.setWatermark(docId, text, opacity) }; watermarkDialog = false
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconToggleButton(checked = selected, onCheckedChange = { onClick() }) {
            Icon(icon, label, tint = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PageCanvas(
    file: File?, version: Long, edits: PageEdits, watermark: Watermark?, tool: Tool?,
    onAdd: (Annotation) -> Unit, onNoteAt: (Pt) -> Unit, hasText: Boolean,
) {
    val bmp by produceState<Bitmap?>(null, file?.path, version) {
        value = file?.let { withContext(Dispatchers.IO) { ImageOps.decodeFile(it, 1800) } }
    }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        val b = bmp
        if (file == null) { Icon(Icons.Filled.Lock, "Locked"); return@BoxWithConstraints }
        if (b == null) return@BoxWithConstraints
        val maxW = with(density) { maxWidth.toPx() }; val maxH = with(density) { maxHeight.toPx() }
        val scale = min(maxW / b.width, maxH / b.height)
        val w = b.width * scale; val h = b.height * scale
        val image = remember(b) { b.asImageBitmap() }
        var dragStart by remember { mutableStateOf<Offset?>(null) }
        var dragNow by remember { mutableStateOf<Offset?>(null) }
        var stroke by remember { mutableStateOf<List<Pt>>(emptyList()) }

        Box(Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() })) {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            val gestures = when (tool) {
                null -> Modifier
                Tool.NOTE -> Modifier.pointerInput(tool, w, h) { detectTapGestures { onNoteAt(Pt(it.x / w, it.y / h)) } }
                Tool.HIGHLIGHT -> Modifier.pointerInput(tool, w, h) {
                    detectDragGestures(
                        onDragStart = { dragStart = it; dragNow = it },
                        onDrag = { ch, _ -> ch.consume(); dragNow = ch.position },
                        onDragEnd = {
                            val s = dragStart; val e = dragNow
                            if (s != null && e != null) onAdd(Annotation.Highlight(
                                min(s.x, e.x) / w, min(s.y, e.y) / h, max(s.x, e.x) / w, max(s.y, e.y) / h,
                            ))
                            dragStart = null; dragNow = null
                        },
                    )
                }
                Tool.DRAW -> Modifier.pointerInput(tool, w, h) {
                    detectDragGestures(
                        onDragStart = { stroke = listOf(Pt(it.x / w, it.y / h)) },
                        onDrag = { ch, _ -> ch.consume(); stroke = stroke + Pt(ch.position.x / w, ch.position.y / h) },
                        onDragEnd = { if (stroke.size > 1) onAdd(Annotation.Ink(stroke)); stroke = emptyList() },
                    )
                }
            }
            Canvas(Modifier.fillMaxSize().then(gestures)) {
                // Same renderer as export, so what you see is what gets exported.
                val live = buildList {
                    addAll(edits.annotations)
                    val s = dragStart; val e = dragNow
                    if (s != null && e != null) add(Annotation.Highlight(min(s.x, e.x) / w, min(s.y, e.y) / h, max(s.x, e.x) / w, max(s.y, e.y) / h))
                    if (stroke.size > 1) add(Annotation.Ink(stroke))
                }
                drawIntoCanvas { AnnotationRenderer.draw(it.nativeCanvas, size.width, size.height, PageEdits(live), watermark) }
            }
            if (!hasText && tool == null) Text(
                "Text recognition pending…", style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomCenter).offset(y = 2.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)).padding(4.dp),
            )
        }
    }
}

@Composable
private fun WatermarkDialog(d: DocumentEntity, onDismiss: () -> Unit, onSave: (String?, Float) -> Unit) {
    var text by remember { mutableStateOf(d.watermarkText.orEmpty()) }
    var opacity by remember { mutableFloatStateOf(d.watermarkOpacity) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Watermark") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, label = { Text("Text, e.g. CONFIDENTIAL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text("Opacity ${(opacity * 100).toInt()}%")
                Slider(opacity, { opacity = it }, valueRange = 0.05f..0.6f)
                Text("Shown on every page and applied to exports. The original scan is not changed.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.ifBlank { null }, opacity) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (d.watermarkText != null) TextButton(onClick = { onSave(null, opacity) }) { Text("Remove") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
