@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.export

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fax
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.ads.AdsManager
import com.mobitechtechnologies.scanviora.cloud.Integrations
import com.mobitechtechnologies.scanviora.core.FileNames
import com.mobitechtechnologies.scanviora.core.PageSelection
import com.mobitechtechnologies.scanviora.export.ExportFormat
import com.mobitechtechnologies.scanviora.export.ExportQuality
import com.mobitechtechnologies.scanviora.export.ExportRequest
import com.mobitechtechnologies.scanviora.export.ExportResult
import com.mobitechtechnologies.scanviora.export.PrintHelper
import com.mobitechtechnologies.scanviora.export.ShareHelper
import com.mobitechtechnologies.scanviora.ui.common.BusyOverlay
import com.mobitechtechnologies.scanviora.ui.common.SectionLabel
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(docId: Long, onBack: () -> Unit) {
    val c = appContainer()
    val repo = c.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val doc by remember(docId) { repo.observeDocument(docId) }.collectAsState(null)
    val pages by remember(docId) { repo.observePages(docId) }.collectAsState(emptyList())

    var format by remember { mutableStateOf(ExportFormat.SEARCHABLE_PDF) }
    var quality by remember { mutableStateOf(ExportQuality.STANDARD) }
    var fileName by remember { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf("") }
    var annotations by remember { mutableStateOf(true) }
    var protect by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var pendingSave by remember { mutableStateOf<ExportResult?>(null) }
    var exported by remember { mutableStateOf(false) }
    val activity = context as? android.app.Activity
    // Natural break: an interstitial may show when leaving after a finished export (frequency-capped).
    fun leave() { if (exported && activity != null) AdsManager.showInterstitialThen(activity, onBack) else onBack() }
    BackHandler { leave() }
    LaunchedEffect(doc?.title) { if (fileName == null) doc?.let { fileName = FileNames.sanitize(it.title) } }

    val isPdf = format == ExportFormat.PDF || format == ExportFormat.SEARCHABLE_PDF
    val indices = PageSelection.parse(selection, pages.size)

    fun onSaved(uri: Uri?) {
        val r = pendingSave ?: return
        pendingSave = null
        if (uri == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ShareHelper.copyTo(context, r.saveFile, uri) }.isSuccess }
            if (ok) exported = true
            snackbar.showSnackbar(if (ok) "Saved" else "Couldn't save to that location")
        }
    }
    // One launcher per MIME type so the system picker suggests the right extension.
    val saveLaunchers = mapOf(
        "application/pdf" to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { onSaved(it) },
        "image/jpeg" to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { onSaved(it) },
        "application/zip" to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { onSaved(it) },
        ExportFormat.DOCX.mime to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.DOCX.mime)) { onSaved(it) },
        "text/plain" to rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { onSaved(it) },
    )

    suspend fun build(forPrint: Boolean = false): ExportResult? {
        val d = doc ?: return null
        val sel = indices ?: run { snackbar.showSnackbar("Check the page selection, e.g. 1-3, 5"); return null }
        val fmt = if (forPrint) ExportFormat.PDF else format
        if (!forPrint && isPdf && protect && password.length < 4) { snackbar.showSnackbar("Use a password of at least 4 characters"); return null }
        val needsText = fmt == ExportFormat.SEARCHABLE_PDF || fmt == ExportFormat.DOCX || fmt == ExportFormat.TXT
        if (needsText && !d.locked) { busy = "Recognizing text…"; repo.runOcr(docId) }
        busy = "Exporting…"
        return try {
            val exportPages = repo.exportPages(docId, sel)
            withContext(Dispatchers.Default) {
                c.exporter.export(
                    ExportRequest(
                        title = d.title, fileName = fileName ?: d.title, format = fmt, quality = quality, pages = exportPages,
                        watermark = repo.watermarkOf(d), includeAnnotations = annotations,
                        pdfPassword = if (!forPrint && protect) password else null,
                    )
                )
            }
        } catch (e: Throwable) {
            snackbar.showSnackbar("Export failed: ${e.message ?: e.javaClass.simpleName}"); null
        } finally { busy = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Export & share") },
                navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                SectionLabel("Format")
                ExportFormat.entries.forEach { f ->
                    Row(Modifier.fillMaxWidth().selectable(format == f, onClick = { format = f }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(format == f, onClick = { format = f })
                        Column {
                            Text(f.label, style = MaterialTheme.typography.titleMedium)
                            Text(describe(f), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (format == ExportFormat.DOCX) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(
                        "Word export contains editable recognized text, one section per page in page order. " +
                            "Complex layouts — columns, tables, fonts and images — may change or be lost. Check the result before sharing.",
                        Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }

                SectionLabel("Options")
                OutlinedTextField(fileName.orEmpty(), { fileName = it }, label = { Text("File name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    selection, { selection = it }, label = { Text("Pages (blank = all ${pages.size})") }, placeholder = { Text("e.g. 1-3, 5") },
                    isError = indices == null, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                if (format != ExportFormat.DOCX && format != ExportFormat.TXT) {
                    Spacer(Modifier.height(8.dp))
                    Text("Quality", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExportQuality.entries.forEach { q -> FilterChip(quality == q, { quality = q }, { Text(q.label) }) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Include highlights, drawings, notes & watermark", Modifier.weight(1f))
                        Switch(annotations, { annotations = it })
                    }
                }
                if (isPdf) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Password-protect PDF (AES-256)", Modifier.weight(1f))
                        Switch(protect, { protect = it })
                    }
                    if (protect) OutlinedTextField(
                        password, { password = it }, label = { Text("PDF password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    )
                }

                SectionLabel("Send")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = busy == null && pages.isNotEmpty(), onClick = {
                        scope.launch { build()?.let { r -> ShareHelper.share(context, r.files, r.mime, fileName ?: "Scan"); exported = true } }
                    }) { Icon(Icons.Filled.Share, null); Spacer(Modifier.padding(3.dp)); Text("Share") }
                    OutlinedButton(enabled = busy == null && pages.isNotEmpty(), onClick = {
                        scope.launch {
                            build()?.let { r -> pendingSave = r; saveLaunchers[r.saveMime]?.launch(r.saveFile.name) }
                        }
                    }) { Icon(Icons.Filled.Save, null); Spacer(Modifier.padding(3.dp)); Text("Save to device") }
                    OutlinedButton(enabled = busy == null && pages.isNotEmpty(), onClick = {
                        scope.launch { build(forPrint = true)?.let { r -> PrintHelper.printPdf(context, r.saveFile, fileName ?: "Scanviora"); exported = true } }
                    }) { Icon(Icons.Filled.Print, null); Spacer(Modifier.padding(3.dp)); Text("Print") }
                    OutlinedButton(enabled = false, onClick = {}) { Icon(Icons.Filled.Fax, null); Spacer(Modifier.padding(3.dp)); Text("Fax") }
                }
                if (!Integrations.faxConfigured) Text(Integrations.FAX_SETUP_HINT, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(24.dp))
            }
            busy?.let { BusyOverlay(it) }
        }
    }
}

private fun describe(f: ExportFormat) = when (f) {
    ExportFormat.PDF -> "Images only, smallest choice for printing"
    ExportFormat.SEARCHABLE_PDF -> "Images plus an invisible text layer you can select and search"
    ExportFormat.JPG -> "One image per page"
    ExportFormat.DOCX -> "Editable text for Microsoft Word, Google Docs, LibreOffice"
    ExportFormat.TXT -> "Plain recognized text"
}
