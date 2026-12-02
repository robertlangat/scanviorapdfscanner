package com.mobitechtechnologies.scanviora.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Insert suspend fun insert(doc: DocumentEntity): Long
    @Update suspend fun update(doc: DocumentEntity)
    @Query("SELECT * FROM documents WHERE id = :id") suspend fun get(id: Long): DocumentEntity?
    @Query("SELECT * FROM documents WHERE id = :id") fun observe(id: Long): Flow<DocumentEntity?>
    @Query("DELETE FROM documents WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM documents WHERE status = 'DRAFT' ORDER BY updatedAt DESC LIMIT 1") fun observeDraft(): Flow<DocumentEntity?>
    @Query("SELECT * FROM documents WHERE status = 'SAVED'") suspend fun allSaved(): List<DocumentEntity>

    @Query(
        """
        SELECT d.*,
          (SELECT p.thumbFile FROM pages p WHERE p.documentId = d.id ORDER BY p.position LIMIT 1) AS coverThumb,
          (SELECT COUNT(*) FROM pages p WHERE p.documentId = d.id) AS pageCount,
          (SELECT GROUP_CONCAT(t.name, ', ') FROM tags t JOIN document_tags dt ON dt.tagId = t.id WHERE dt.documentId = d.id) AS tags
        FROM documents d WHERE d.status = 'SAVED'
        """
    )
    fun observeLibrary(): Flow<List<DocumentSummary>>
}

@Dao
interface PageDao {
    @Insert suspend fun insert(page: PageEntity): Long
    @Update suspend fun update(page: PageEntity)
    @Update suspend fun updateAll(pages: List<PageEntity>)
    @Query("SELECT * FROM pages WHERE id = :id") suspend fun get(id: Long): PageEntity?
    @Query("SELECT * FROM pages WHERE id = :id") fun observe(id: Long): Flow<PageEntity?>
    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY position") suspend fun forDocument(docId: Long): List<PageEntity>
    @Query("SELECT * FROM pages WHERE documentId = :docId ORDER BY position") fun observeForDocument(docId: Long): Flow<List<PageEntity>>
    @Query("DELETE FROM pages WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM pages WHERE documentId = :docId") suspend fun nextPosition(docId: Long): Int
}

@Dao
interface FolderDao {
    @Insert suspend fun insert(folder: FolderEntity): Long
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<FolderEntity>>
    @Query("DELETE FROM folders WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE folders SET name = :name WHERE id = :id") suspend fun rename(id: Long, name: String)
}

@Dao
abstract class TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insert(tag: TagEntity): Long
    @Query("SELECT * FROM tags WHERE name = :name COLLATE NOCASE LIMIT 1") abstract suspend fun byName(name: String): TagEntity?
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE") abstract fun observeAll(): Flow<List<TagEntity>>
    @Query("SELECT t.* FROM tags t JOIN document_tags dt ON dt.tagId = t.id WHERE dt.documentId = :docId ORDER BY t.name")
    abstract suspend fun forDocument(docId: Long): List<TagEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun link(ref: DocumentTagCrossRef)
    @Query("DELETE FROM document_tags WHERE documentId = :docId") abstract suspend fun clearLinks(docId: Long)
    @Query("DELETE FROM tags WHERE id NOT IN (SELECT tagId FROM document_tags)") abstract suspend fun pruneUnused()

    @Transaction
    open suspend fun setTags(docId: Long, names: List<String>) {
        clearLinks(docId)
        for (n in names.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }) {
            val id = byName(n)?.id ?: insert(TagEntity(name = n))
            link(DocumentTagCrossRef(docId, id))
        }
        pruneUnused()
    }
}

@Dao
abstract class SearchDao {
    @Insert abstract suspend fun insertAll(entries: List<SearchEntry>)
    @Query("DELETE FROM search_index WHERE documentId = :docId") abstract suspend fun deleteForDoc(docId: String)
    @Query("DELETE FROM search_index") abstract suspend fun clear()

    @Query(
        """
        SELECT documentId, pageIndex, snippet(search_index, '[', ']', '…', -1, 12) AS snippet
        FROM search_index WHERE search_index MATCH :match LIMIT 200
        """
    )
    abstract suspend fun search(match: String): List<SearchHitRow>

    @Transaction
    open suspend fun replaceForDoc(docId: String, entries: List<SearchEntry>) {
        deleteForDoc(docId)
        if (entries.isNotEmpty()) insertAll(entries)
    }
}
