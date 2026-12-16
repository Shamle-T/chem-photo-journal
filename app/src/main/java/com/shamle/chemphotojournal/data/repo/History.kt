package com.shamle.chemphotojournal.data.repo

import com.shamle.chemphotojournal.data.db.AuditEventEntity
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

object AuditAction {
    const val CREATE = "CREATE"
    const val UPDATE = "UPDATE"
    const val DELETE = "DELETE"
    const val RESTORE = "RESTORE"
    /** An older snapshot was written back (the history itself is never rewritten). */
    const val RESTORE_VERSION = "RESTORE_VERSION"
    /** Removed from the recycle bin for good; the final state is kept in beforeJson. */
    const val PURGE = "PURGE"
}

object JournalEvent {
    const val PROJECT_CREATED = "PROJECT_CREATED"
    const val SESSION_STARTED = "SESSION_STARTED"
    const val SESSION_FINISHED = "SESSION_FINISHED"
    const val PHOTO_CAPTURED = "PHOTO_CAPTURED"
    const val NOTE_ADDED = "NOTE_ADDED"
    const val COMPOUND_CREATED = "COMPOUND_CREATED"
}

/** Writes the append-only audit trail and automatic daily-log entries. */
@Singleton
class History @Inject constructor(private val db: AppDatabase) {
    val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    suspend fun audit(projectId: Long, entityType: String, entityId: Long, action: String, beforeJson: String?, afterJson: String?) {
        val version = db.audit().latestVersion(entityType, entityId) + 1
        db.audit().insert(
            AuditEventEntity(
                projectId = projectId, entityType = entityType, entityId = entityId, action = action,
                occurredAt = System.currentTimeMillis(), beforeJson = beforeJson, afterJson = afterJson, version = version,
            )
        )
    }

    suspend fun journal(projectId: Long, eventType: String, summary: String, targetType: String? = null, targetId: Long? = null, body: String? = null, at: Long = System.currentTimeMillis()) {
        val now = System.currentTimeMillis()
        db.journal().insert(
            JournalEntryEntity(
                projectId = projectId, eventType = eventType, targetType = targetType, targetId = targetId,
                occurredAt = at, summary = summary, body = body, createdAt = now, updatedAt = now,
            )
        )
    }
}
