@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.ocr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.export.ShareHelper
import com.mobitechtechnologies.scanviora.ocr.OcrEngine
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.launch

@Composable
fun OcrTextScreen(docId: Long, pageIndex: Int, onBack: () -> Unit) {
    val c = appContainer()
    val repo = c.repository
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val doc by remember(docId) { repo.observeDocument(docId) }.collectAsState(null)
    val pages by remember(docId) { repo.observePages(docId) }.collectAsState(emptyList())
    val page = pages.getOrNull(pageIndex)
    val d = doc
    val stored = if (d != null && page != null) repo.secretsFor(d, page).ocrText else null
    var text by remember(page?.id) { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    LaunchedEffect(stored) { if (text == null || text == "") text = stored ?: "" }
    val readOnly = d?.locked == true

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Text · page ${pageIndex + 1}") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { clipboard.setText(AnnotatedString(text.orEmpty())); scope.launch { snackbar.showSnackbar("Copied") } }) {
                        Icon(Icons.Filled.ContentCopy, "Copy")
                    }
                    IconButton(onClick = { ShareHelper.shareText(context, text.orEmpty(), d?.title ?: "Scanviora") }) { Icon(Icons.Filled.Share, "Share text") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize()) {
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (stored == null && !running && !readOnly) {
                Text("No text has been recognized on this page yet.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { scope.launch { running = true; repo.runOcr(docId); running = false } }) { Text("Recognize text now") }
                Spacer(Modifier.height(12.dp))
            }
            OutlinedTextField(
                value = text.orEmpty(), onValueChange = { text = it }, readOnly = readOnly,
                label = { Text(if (page?.ocrSource == "pdf-text") "Text from the PDF's text layer" else "Recognized text (you can correct it)") },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !readOnly && page != null && text != stored, onClick = {
                    val p = page ?: return@Button
                    scope.launch { repo.updateOcrText(p.id, text.orEmpty()); snackbar.showSnackbar("Corrections saved and indexed") }
                }) { Text("Save corrections") }
                OutlinedButton(enabled = !readOnly && text != stored, onClick = { text = stored ?: "" }) { Text("Revert") }
            }
            Spacer(Modifier.height(8.dp))
            Text(OcrEngine.SUPPORTED_LANGUAGES_NOTE, style = MaterialTheme.typography.bodySmall)
        }
    }
}
