package com.mobitechtechnologies.scanviora.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

object DocStatus {
    const val DRAFT = "DRAFT"
    const val SAVED = "SAVED"
}

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "documents",
    foreignKeys = [ForeignKey(entity = FolderEntity::class, parentColumns = ["id"], childColumns = ["folderId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("folderId"), Index("status")],
)
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val status: String = DocStatus.DRAFT,
    val folderId: Long? = null,
    val favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Per-document password lock (AES-GCM, PBKDF2 key). */
    val locked: Boolean = false,
    val lockSalt: String? = null,
    val lockVerifier: String? = null,
    val watermarkText: String? = null,
    val watermarkOpacity: Float = 0.18f,
)

@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("documentId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val position: Int,
    /** Untouched capture/import, relative to the library root. Never overwritten by edits. */
    val originalFile: String,
    val processedFile: String,
    val thumbFile: String,
    /** Crop corners, normalized; null = full frame. */
    val quad: String? = null,
    val filter: String = "ENHANCED_COLOR",
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val rotation: Int = 0,
    val ocrText: String? = null,
    val ocrLinesJson: String? = null,
    /** "mlkit" | "pdf-text" | "user" */
    val ocrSource: String? = null,
    /** Annotations (highlights/ink/notes), applied only on export. */
    val editsJson: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Entity(
    tableName = "document_tags",
    primaryKeys = ["documentId", "tagId"],
    foreignKeys = [
        ForeignKey(entity = DocumentEntity::class, parentColumns = ["id"], childColumns = ["documentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TagEntity::class, parentColumns = ["id"], childColumns = ["tagId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tagId")],
)
data class DocumentTagCrossRef(val documentId: Long, val tagId: Long)

/**
 * Local full-text index. One row per page (pageIndex >= 0) plus one row for the
 * title/tags (pageIndex = -1). Locked and draft documents are never indexed.
 */
// Note: "docid" is reserved by FTS4 (alias of rowid), hence documentId.
@Fts4(notIndexed = ["documentId", "pageIndex"])
@Entity(tableName = "search_index")
data class SearchEntry(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "rowid") val rowId: Int = 0,
    val documentId: String,
    val pageIndex: String,
    val title: String,
    val tags: String,
    val body: String,
)

data class SearchHitRow(val documentId: String, val pageIndex: String, val snippet: String)

data class DocumentSummary(
    @Embedded val doc: DocumentEntity,
    val coverThumb: String?,
    val pageCount: Int,
    val tags: String?,
)
