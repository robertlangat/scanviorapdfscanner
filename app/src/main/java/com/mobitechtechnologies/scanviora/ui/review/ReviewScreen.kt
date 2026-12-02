@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.review

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.mobitechtechnologies.scanviora.data.db.DocStatus
import com.mobitechtechnologies.scanviora.data.db.PageEntity
import com.mobitechtechnologies.scanviora.ui.common.BusyOverlay
import com.mobitechtechnologies.scanviora.ui.common.FileImage
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ReviewScreen(
    docId: Long, addPages: () -> Unit, retake: (Long) -> Unit, editPage: (Long) -> Unit,
    onSaved: () -> Unit, onDiscarded: () -> Unit, onBack: () -> Unit,
) {
    val c = appContainer()
    val repo = c.repository
    val scope = rememberCoroutineScope()
    val doc by remember(docId) { repo.observeDocument(docId) }.collectAsState(null)
    val pages by remember(docId) { repo.observePages(docId) }.collectAsState(emptyList())
    var title by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(doc?.title) { if (title == null) doc?.let { title = it.title } }
    val isDraft = doc?.status == DocStatus.DRAFT

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = "Importing…"
            val r = repo.importImages(docId, uris)
            busy = null
            if (r.errors.isNotEmpty()) snackbar.showSnackbar("Skipped: " + r.errors.joinToString("; "))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isDraft) "Review scan" else "Manage pages") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (isDraft) TextButton(onClick = { confirmDiscard = true }) { Text("Discard") } },
            )
        },
        bottomBar = {
            BottomAppBar {
                IconButton(onClick = addPages) { Icon(Icons.Filled.AddAPhoto, "Scan more pages") }
                IconButton(onClick = { pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, "Add photos")
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = pages.isNotEmpty() && busy == null,
                    onClick = {
                        scope.launch {
                            busy = "Saving…"
                            repo.saveDraft(docId, title.orEmpty())
                            val autoOcr = c.settings.settings.first().autoOcr
                            // OCR continues in the app scope even if the user navigates away.
                            if (autoOcr) c.appScope.launch { repo.runOcr(docId) }
                            busy = null
                            onSaved()
                        }
                    },
                    modifier = Modifier.padding(end = 8.dp),
                ) { Text(if (isDraft) "Save (${pages.size})" else "Done") }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    OutlinedTextField(
                        value = title.orEmpty(), onValueChange = { title = it }, label = { Text("Document name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (pages.isEmpty()) item { Text("No pages yet. Scan or add photos below.", style = MaterialTheme.typography.bodyMedium) }
                itemsIndexed(pages, key = { _, p -> p.id }) { i, p ->
                    PageRow(
                        index = i, count = pages.size, page = p, c = c,
                        onUp = { scope.launch { repo.movePage(docId, i, i - 1) } },
                        onDown = { scope.launch { repo.movePage(docId, i, i + 1) } },
                        onRotate = { scope.launch { busy = "Rotating…"; repo.rotatePage(p.id, 90); busy = null } },
                        onEdit = { editPage(p.id) },
                        onRetake = { retake(p.id) },
                        onDelete = { scope.launch { repo.deletePage(p.id) } },
                    )
                }
            }
            busy?.let { BusyOverlay(it) }
        }
    }

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard this scan?") },
        text = { Text("All ${pages.size} page(s) will be deleted.") },
        confirmButton = { TextButton(onClick = { confirmDiscard = false; scope.launch { repo.discardDraft(docId); onDiscarded() } }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep") } },
    )
}

@Composable
private fun PageRow(
    index: Int, count: Int, page: PageEntity, c: com.mobitechtechnologies.scanviora.AppContainer,
    onUp: () -> Unit, onDown: () -> Unit, onRotate: () -> Unit, onEdit: () -> Unit, onRetake: () -> Unit, onDelete: () -> Unit,
) {
    Card {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            FileImage(
                c.files.resolve(page.thumbFile), Modifier.size(84.dp, 108.dp).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onEdit),
                version = page.updatedAt, contentScale = ContentScale.Fit, contentDescription = "Page ${index + 1}",
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Page ${index + 1}", style = MaterialTheme.typography.titleMedium)
                Text(page.filter.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() } + if (page.quad != null) " · cropped" else "",
                    style = MaterialTheme.typography.bodySmall)
                Row {
                    IconButton(onClick = onUp, enabled = index > 0) { Icon(Icons.Filled.ArrowUpward, "Move up") }
                    IconButton(onClick = onDown, enabled = index < count - 1) { Icon(Icons.Filled.ArrowDownward, "Move down") }
                    IconButton(onClick = onRotate) { Icon(Icons.Filled.Rotate90DegreesCw, "Rotate") }
                }
                Row {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Crop, "Crop and enhance") }
                    IconButton(onClick = onRetake) { Icon(Icons.Filled.Replay, "Retake") }
                    IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete page") }
                }
            }
        }
    }
}
