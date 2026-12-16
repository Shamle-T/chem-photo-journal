package com.shamle.chemphotojournal.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable
import com.shamle.chemphotojournal.core.model.FieldCategory
import com.shamle.chemphotojournal.core.model.FieldDataType

// All timestamps are epoch milliseconds (UTC). Soft deletion uses deletedAt != null.

@Serializable
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String? = null,
    val namingTemplate: String,
    val driveFolderId: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "compounds",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("projectId"), Index("code")],
)
data class CompoundEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val displayName: String,
    val code: String,
    val notes: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "field_definitions",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["projectId", "key"], unique = true)],
)
data class FieldDefinitionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val key: String,
    val displayName: String,
    val category: FieldCategory,
    val dataType: FieldDataType,
    val unit: String? = null,
    val shortCode: String? = null,
    val sortOrder: Int,
    val active: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
@Entity(
    tableName = "field_options",
    foreignKeys = [ForeignKey(FieldDefinitionEntity::class, ["id"], ["fieldId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("fieldId")],
)
data class FieldOptionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fieldId: Long,
    val label: String,
    val code: String? = null,
    val sortOrder: Int,
    val active: Boolean = true,
)

@Serializable
@Entity(
    tableName = "capture_sessions",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CompoundEntity::class, ["id"], ["compoundId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("projectId"), Index("compoundId"), Index("startedAt")],
)
data class CaptureSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val compoundId: Long?,
    val batchNumber: String?,
    val generatedCode: String,
    val codeOverride: String?,
    val sharedNote: String?,
    val applyNoteToPhotos: Boolean,
    val startedAt: Long,
    val endedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "session_field_values",
    foreignKeys = [
        ForeignKey(CaptureSessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(FieldDefinitionEntity::class, ["id"], ["fieldId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("sessionId"), Index("fieldId"), Index("optionId")],
)
data class SessionFieldValueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val fieldId: Long,
    val optionId: Long? = null,
    val rawValue: String? = null,
)

@Serializable
@Entity(
    tableName = "photos",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CaptureSessionEntity::class, ["id"], ["sessionId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(CompoundEntity::class, ["id"], ["compoundId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("projectId"), Index("sessionId"), Index("compoundId"), Index("capturedAt"), Index(value = ["mediaStoreUri"], unique = true)],
)
data class PhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val sessionId: Long?,
    val compoundId: Long?,
    val mediaStoreUri: String,
    val localDisplayName: String,
    val capturedAt: Long,
    val importedAt: Long,
    val width: Int? = null,
    val height: Int? = null,
    val batchNumber: String? = null,
    val generatedCode: String = "",
    val codeOverride: String? = null,
    /** This photo's own note (a snapshot of the session note, plus anything added later). */
    val note: String? = null,
    val favorite: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
@Entity(
    tableName = "photo_field_values",
    foreignKeys = [
        ForeignKey(PhotoEntity::class, ["id"], ["photoId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(FieldDefinitionEntity::class, ["id"], ["fieldId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("photoId"), Index("fieldId"), Index("optionId")],
)
data class PhotoFieldValueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val fieldId: Long,
    val optionId: Long? = null,
    val rawValue: String? = null,
)

/** Extra timestamped notes on any entity (project, compound, session, photo). */
@Serializable
@Entity(tableName = "notes", indices = [Index("projectId"), Index(value = ["targetType", "targetId"])])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val targetType: String,
    val targetId: Long,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
@Entity(tableName = "journal_entries", indices = [Index("projectId"), Index("occurredAt")])
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val eventType: String,
    val targetType: String? = null,
    val targetId: Long? = null,
    val occurredAt: Long,
    val summary: String,
    val body: String? = null,
    val isManual: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

/** Append-only history. Never updated or deleted by the app. */
@Serializable
@Entity(tableName = "audit_events", indices = [Index("projectId"), Index(value = ["entityType", "entityId"])])
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val entityType: String,
    val entityId: Long,
    val action: String,
    val occurredAt: Long,
    val beforeJson: String? = null,
    val afterJson: String? = null,
    val version: Int,
)

/** One user-selected photo upload to the project's Drive folder (Milestone 5). Status: core UploadStatus names. */
@Serializable
@Entity(
    tableName = "upload_records",
    foreignKeys = [ForeignKey(PhotoEntity::class, ["id"], ["photoId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("photoId"), Index("status")],
)
data class UploadRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val projectId: Long,
    val driveFolderId: String?,
    val driveFileId: String? = null,
    val uploadFilename: String,
    val status: String,
    val bytesUploaded: Long = 0,
    val totalBytes: Long = 0,
    val error: String? = null,
    val queuedAt: Long,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    // Milestone 5 additions.
    val webViewLink: String? = null,
    /** Drive resumable-session URI, kept so a retry resumes instead of starting over. */
    val sessionUri: String? = null,
    val attempts: Int = 0,
    val mimeType: String = "image/jpeg",
)

object TargetType {
    const val PROJECT = "PROJECT"
    const val COMPOUND = "COMPOUND"
    const val SESSION = "SESSION"
    const val PHOTO = "PHOTO"
    const val FIELD = "FIELD"
    const val JOURNAL = "JOURNAL"
}
