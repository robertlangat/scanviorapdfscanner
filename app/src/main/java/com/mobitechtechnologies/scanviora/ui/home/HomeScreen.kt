@file:OptIn(ExperimentalMaterial3Api::class)

package com.mobitechtechnologies.scanviora.ui.home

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mobitechtechnologies.scanviora.ads.BannerAd
import com.mobitechtechnologies.scanviora.data.SearchResult
import com.mobitechtechnologies.scanviora.data.SortOrder
import com.mobitechtechnologies.scanviora.data.db.DocumentSummary
import com.mobitechtechnologies.scanviora.ui.common.BusyOverlay
import com.mobitechtechnologies.scanviora.ui.common.FileImage
import com.mobitechtechnologies.scanviora.ui.common.SectionLabel
import com.mobitechtechnologies.scanviora.ui.common.TextPromptDialog
import com.mobitechtechnologies.scanviora.ui.common.appContainer
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private sealed interface HomeDialog {
    data class Rename(val doc: DocumentSummary) : HomeDialog
    data class Tags(val doc: DocumentSummary, val current: String) : HomeDialog
    data class Move(val doc: DocumentSummary) : HomeDialog
    data class Delete(val doc: DocumentSummary) : HomeDialog
    data class Lock(val doc: DocumentSummary) : HomeDialog
    data class RemoveLock(val doc: DocumentSummary) : HomeDialog
    data class OpenLocked(val doc: DocumentSummary) : HomeDialog
    data object NewFolder : HomeDialog
}

@Composable
fun HomeScreen(openCamera: () -> Unit, openReview: (Long) -> Unit, openViewer: (Long, Int) -> Unit, openSettings: () -> Unit) {
    val c = appContainer()
    val vm: HomeViewModel = viewModel { HomeViewModel(c) }
    val docs by vm.documents.collectAsState()
    val folders by vm.folders.collectAsState()
    val tags by vm.tags.collectAsState()
    val filter by vm.filter.collectAsState()
    val sort by vm.sort.collectAsState()
    val query by vm.query.collectAsState()
    val results by vm.results.collectAsState()
    val draft by vm.draft.collectAsState()
    val busy by vm.busy.collectAsState()
    val message by vm.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    var importMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        vm.importImages(uris, openReview)
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> vm.importPdf(uri, openReview) }

    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }

    val openDoc: (DocumentSummary, Int) -> Unit = { d, page ->
        if (d.doc.locked && d.doc.id !in c.repository.unlockedDocs.value) dialog = HomeDialog.OpenLocked(d) else openViewer(d.doc.id, page)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.DocumentScanner, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Scanviora", style = MaterialTheme.typography.headlineMedium)
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { importMenu = true }) { Icon(Icons.Filled.Add, "Import") }
                        DropdownMenu(importMenu, onDismissRequest = { importMenu = false }) {
                            DropdownMenuItem(text = { Text("Import photos") }, leadingIcon = { Icon(Icons.Filled.Image, null) }, onClick = {
                                importMenu = false
                                pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            })
                            DropdownMenuItem(text = { Text("Import PDF") }, leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) }, onClick = {
                                importMenu = false; pickPdf.launch(arrayOf("application/pdf"))
                            })
                        }
                    }
                    IconButton(onClick = openSettings) { Icon(Icons.Filled.Settings, "Settings") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { draft?.let { openReview(it.doc.id) } ?: openCamera() },
                icon = { Icon(Icons.Filled.DocumentScanner, null) },
                text = { Text(if (draft != null) "Continue scan" else "Scan") },
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { BannerAd(Modifier.navigationBarsPadding()) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = query, onValueChange = { vm.query.value = it },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Filled.Close, "Clear") } },
                    placeholder = { Text("Search titles, tags and scanned text") },
                    singleLine = true, shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                val r = results
                if (r != null) {
                    SearchResults(r, c, onOpen = { openDoc(it.summary, it.pageIndex) })
                } else {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        item { FilterChip(filter == LibraryFilter.All, { vm.filter.value = LibraryFilter.All }, { Text("All") }) }
                        item { FilterChip(filter == LibraryFilter.Favorites, { vm.filter.value = LibraryFilter.Favorites }, { Text("Favorites") }, leadingIcon = { Icon(Icons.Filled.Favorite, null, Modifier.size(16.dp)) }) }
                        items(folders, key = { "f${it.id}" }) { f ->
                            FilterChip(filter == LibraryFilter.Folder(f.id), { vm.filter.value = LibraryFilter.Folder(f.id) }, { Text(f.name) })
                        }
                        items(tags, key = { "t${it.id}" }) { t ->
                            FilterChip(filter == LibraryFilter.Tag(t.name), { vm.filter.value = LibraryFilter.Tag(t.name) }, { Text("#" + t.name) })
                        }
                        item { IconButton(onClick = { dialog = HomeDialog.NewFolder }) { Icon(Icons.Filled.CreateNewFolder, "New folder") } }
                        item {
                            Box {
                                TextButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, null); Spacer(Modifier.width(4.dp)); Text(sort.label) }
                                DropdownMenu(sortMenu, { sortMenu = false }) {
                                    SortOrder.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { vm.setSort(s); sortMenu = false }) }
                                }
                            }
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(156.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        draft?.let { d ->
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                DraftCard(d, onResume = { openReview(d.doc.id) }, onDiscard = { vm.discardDraft() })
                            }
                        }
                        val f = filter
                        if (f is LibraryFilter.Folder) item(span = { GridItemSpan(maxLineSpan) }) {
                            TextButton(onClick = { vm.deleteFolder(f.id) }) { Text("Delete this folder (documents are kept)") }
                        }
                        if (docs.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState() }
                        else item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Recent scans") }
                        items(docs, key = { it.doc.id }) { d ->
                            DocCard(
                                d, c,
                                onOpen = { openDoc(d, 0) },
                                onFavorite = { vm.toggleFavorite(d.doc.id) },
                                onMenu = { action ->
                                    dialog = when (action) {
                                        "rename" -> HomeDialog.Rename(d)
                                        "move" -> HomeDialog.Move(d)
                                        "delete" -> HomeDialog.Delete(d)
                                        "lock" -> HomeDialog.Lock(d)
                                        "unlock" -> HomeDialog.RemoveLock(d)
                                        "tags" -> { scope.launch { dialog = HomeDialog.Tags(d, vm.tagsOf(d.doc.id).joinToString(", ")) }; null }
                                        else -> null
                                    }
                                },
                            )
                        }
                    }
                }
            }
            busy?.let { BusyOverlay(it) }
        }
    }

    when (val dl = dialog) {
        null -> Unit
        is HomeDialog.Rename -> TextPromptDialog("Rename", dl.doc.doc.title, "Title", onDismiss = { dialog = null }) { vm.rename(dl.doc.doc.id, it); dialog = null }
        is HomeDialog.Tags -> TextPromptDialog("Tags", dl.current, "Comma-separated tags", supporting = "e.g. receipts, tax 2026", onDismiss = { dialog = null }) {
            vm.setTags(dl.doc.doc.id, it); dialog = null
        }
        HomeDialog.NewFolder -> TextPromptDialog("New folder", "", "Folder name", confirm = "Create", onDismiss = { dialog = null }) { vm.createFolder(it); dialog = null }
        is HomeDialog.Move -> AlertDialog(
            onDismissRequest = { dialog = null }, title = { Text("Move to folder") },
            text = {
                LazyColumn {
                    item { Text("No folder", Modifier.fillMaxWidth().clickable { vm.move(dl.doc.doc.id, null); dialog = null }.padding(12.dp)) }
                    items(folders) { f -> Text(f.name, Modifier.fillMaxWidth().clickable { vm.move(dl.doc.doc.id, f.id); dialog = null }.padding(12.dp)) }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text("Close") } },
        )
        is HomeDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null }, title = { Text("Delete \"${dl.doc.doc.title}\"?") },
            text = { Text("The scan, its text and edits are removed from this device.") },
            confirmButton = { TextButton(onClick = { vm.delete(dl.doc.doc.id); dialog = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
        is HomeDialog.Lock -> TextPromptDialog(
            "Protect with password", "", "Password", confirm = "Lock", password = true,
            supporting = "Pages and text are encrypted on this device and hidden from search. There is no way to recover a forgotten password.",
            onDismiss = { dialog = null },
        ) { vm.lock(dl.doc.doc.id, it); dialog = null }
        is HomeDialog.RemoveLock -> TextPromptDialog("Remove password", "", "Current password", confirm = "Remove", password = true, onDismiss = { dialog = null }) {
            vm.removeLock(dl.doc.doc.id, it); dialog = null
        }
        is HomeDialog.OpenLocked -> TextPromptDialog("Locked document", "", "Password", confirm = "Open", password = true, onDismiss = { dialog = null }) {
            val id = dl.doc.doc.id; dialog = null; vm.openLocked(id, it) { openViewer(id, 0) }
        }
    }
}

@Composable
private fun DraftCard(d: DraftInfo, onResume: () -> Unit, onDiscard: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Unsaved scan", style = MaterialTheme.typography.titleMedium)
                Text("${d.pages} page(s) kept safe while you were away", style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onDiscard) { Text("Discard") }
            OutlinedButton(onClick = onResume) { Text("Resume") }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.DocumentScanner, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(16.dp))
        Text("Nothing scanned yet", style = MaterialTheme.typography.titleLarge)
        Text("Tap Scan to capture receipts, notes or contracts.", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DocCard(d: DocumentSummary, c: com.mobitechtechnologies.scanviora.AppContainer, onOpen: () -> Unit, onFavorite: () -> Unit, onMenu: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.clickable(onClick = onOpen), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.8f).background(MaterialTheme.colorScheme.surfaceVariant)) {
            // Locked documents never show a preview.
            FileImage(if (d.doc.locked) null else d.coverThumb?.let { c.files.resolve(it) }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            IconButton(onClick = onFavorite, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(if (d.doc.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Favorite", tint = MaterialTheme.colorScheme.tertiary)
            }
        }
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (d.doc.locked) Icon(Icons.Filled.Lock, "Locked", Modifier.size(14.dp))
                    Text(d.doc.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "${d.pageCount} pg · " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date(d.doc.updatedAt)) + (d.tags?.let { " · #$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    val items = buildList {
                        add("rename" to "Rename"); add("tags" to "Tags"); add("move" to "Move to folder")
                        add(if (d.doc.locked) "unlock" to "Remove password" else "lock" to "Protect with password")
                        add("delete" to "Delete")
                    }
                    items.forEach { (k, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; onMenu(k) }) }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(results: List<SearchResult>, c: com.mobitechtechnologies.scanviora.AppContainer, onOpen: (SearchResult) -> Unit) {
    if (results.isEmpty()) {
        Text("No matches. Locked documents aren't searched.", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(results, key = { it.summary.doc.id }) { r ->
            Card(Modifier.fillMaxWidth().clickable { onOpen(r) }) {
                Row(Modifier.padding(12.dp)) {
                    FileImage(r.summary.coverThumb?.let { c.files.resolve(it) }, Modifier.size(56.dp, 72.dp), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(r.summary.doc.title, style = MaterialTheme.typography.titleMedium)
                        Text("Page ${r.pageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Text(highlightSnippet(r.snippet), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** FTS snippets mark matches with [ and ]; render them bold. */
private fun highlightSnippet(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        val open = s.indexOf('[', i)
        if (open < 0) { append(s.substring(i)); break }
        val close = s.indexOf(']', open)
        if (close < 0) { append(s.substring(i)); break }
        append(s.substring(i, open))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = androidx.compose.ui.graphics.Color(0x55F4A63A))) { append(s.substring(open + 1, close)) }
        i = close + 1
    }
}
