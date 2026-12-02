package com.mobitechtechnologies.scanviora.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobitechtechnologies.scanviora.AppContainer
import com.mobitechtechnologies.scanviora.data.SearchResult
import com.mobitechtechnologies.scanviora.data.SortOrder
import com.mobitechtechnologies.scanviora.data.db.DocumentEntity
import com.mobitechtechnologies.scanviora.data.db.DocumentSummary
import com.mobitechtechnologies.scanviora.data.db.FolderEntity
import com.mobitechtechnologies.scanviora.data.db.TagEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Favorites : LibraryFilter
    data class Folder(val id: Long) : LibraryFilter
    data class Tag(val name: String) : LibraryFilter
}

data class DraftInfo(val doc: DocumentEntity, val pages: Int)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.repository
    val query = MutableStateFlow("")
    val filter = MutableStateFlow<LibraryFilter>(LibraryFilter.All)
    val message = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow<String?>(null)

    private val library = repo.observeLibrary().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val folders: StateFlow<List<FolderEntity>> = repo.observeFolders().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tags: StateFlow<List<TagEntity>> = repo.observeTags().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val sort: StateFlow<SortOrder> = c.settings.settings.map { it.sort }.stateIn(viewModelScope, SharingStarted.Eagerly, SortOrder.DATE_DESC)

    val draft: StateFlow<DraftInfo?> = repo.observeDraft().flatMapLatest { d ->
        if (d == null) flowOf(null) else repo.observePages(d.id).map { DraftInfo(d, it.size) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val documents: StateFlow<List<DocumentSummary>> = combine(library, filter, sort) { list, f, s ->
        val filtered = when (f) {
            LibraryFilter.All -> list
            LibraryFilter.Favorites -> list.filter { it.doc.favorite }
            is LibraryFilter.Folder -> list.filter { it.doc.folderId == f.id }
            is LibraryFilter.Tag -> list.filter { s2 -> s2.tags?.split(", ")?.any { it.equals(f.name, true) } == true }
        }
        when (s) {
            SortOrder.DATE_DESC -> filtered.sortedByDescending { it.doc.updatedAt }
            SortOrder.DATE_ASC -> filtered.sortedBy { it.doc.updatedAt }
            SortOrder.NAME_ASC -> filtered.sortedBy { it.doc.title.lowercase() }
            SortOrder.NAME_DESC -> filtered.sortedByDescending { it.doc.title.lowercase() }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val results: StateFlow<List<SearchResult>?> = combine(query.debounce(200), library) { q, lib -> q to lib }
        .mapLatest { (q, lib) -> if (q.isBlank()) null else repo.search(q, lib) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setSort(s: SortOrder) = viewModelScope.launch { c.settings.setSort(s) }

    fun importImages(uris: List<Uri>, then: (Long) -> Unit) = viewModelScope.launch {
        if (uris.isEmpty()) return@launch
        busy.value = "Importing ${uris.size} image(s)…"
        val id = draft.value?.doc?.id ?: repo.createDraft()
        val r = repo.importImages(id, uris)
        busy.value = null
        report(r.added, r.errors)
        if (r.added > 0 || draft.value != null) then(id) else repo.discardDraftIfEmpty(id)
    }

    fun importPdf(uri: Uri?, then: (Long) -> Unit) = viewModelScope.launch {
        if (uri == null) return@launch
        busy.value = "Importing PDF…"
        val id = draft.value?.doc?.id ?: repo.createDraft()
        val r = repo.importPdf(id, uri)
        busy.value = null
        report(r.added, r.errors)
        if (r.added > 0) then(id) else repo.discardDraftIfEmpty(id)
    }

    private fun report(added: Int, errors: List<String>) {
        message.value = when {
            errors.isEmpty() -> null
            added == 0 -> errors.joinToString("\n")
            else -> "Imported $added page(s). Skipped: " + errors.joinToString("; ")
        }
    }

    fun discardDraft() = viewModelScope.launch { draft.value?.let { repo.discardDraft(it.doc.id) } }
    fun toggleFavorite(id: Long) = viewModelScope.launch { repo.toggleFavorite(id) }
    fun rename(id: Long, t: String) = viewModelScope.launch { repo.rename(id, t) }
    fun delete(id: Long) = viewModelScope.launch { repo.deleteDocument(id) }
    fun move(id: Long, folder: Long?) = viewModelScope.launch { repo.moveToFolder(id, folder) }
    fun createFolder(name: String) = viewModelScope.launch { repo.createFolder(name) }
    fun deleteFolder(id: Long) = viewModelScope.launch { repo.deleteFolder(id); filter.value = LibraryFilter.All }
    fun setTags(id: Long, csv: String) = viewModelScope.launch { repo.setTags(id, csv.split(',')) }
    suspend fun tagsOf(id: Long) = repo.tagsFor(id)

    fun lock(id: Long, pw: String) = viewModelScope.launch {
        busy.value = "Encrypting…"
        val ok = repo.lockDocument(id, pw.toCharArray())
        busy.value = null
        message.value = if (ok) "Document locked. It's hidden from search and previews." else "Couldn't lock this document."
    }

    fun removeLock(id: Long, pw: String) = viewModelScope.launch {
        busy.value = "Decrypting…"
        val ok = repo.removeLock(id, pw.toCharArray())
        busy.value = null
        message.value = if (ok) "Password removed." else "Wrong password."
    }

    fun openLocked(id: Long, pw: String, then: () -> Unit) = viewModelScope.launch {
        busy.value = "Unlocking…"
        val ok = repo.openLocked(id, pw.toCharArray())
        busy.value = null
        if (!ok) { message.value = "Wrong password."; return@launch }
        then()
    }
}
