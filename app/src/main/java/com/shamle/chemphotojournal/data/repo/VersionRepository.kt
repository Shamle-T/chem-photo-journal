package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.AuditEventEntity
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

sealed interface RestoreResult {
    data object Done : RestoreResult
    data object NoChange : RestoreResult
    data class Failed(val reason: String) : RestoreResult
}

/**
 * Reads the append-only audit trail and writes an older snapshot back. Restoring never touches
 * existing events: it changes the live row and appends a new RESTORE_VERSION event.
 */
@Singleton
class VersionRepository @Inject constructor(
    private val db: AppDatabase,
    private val history: History,
) {
    companion object {
        val RESTORABLE = setOf(TargetType.PHOTO, TargetType.COMPOUND, TargetType.JOURNAL)

        /** The JSON state a restore would write back: state after the event, or before it. */
        fun stateOf(event: AuditEventEntity, useBefore: Boolean): String? =
            (if (useBefore) event.beforeJson else event.afterJson)?.takeIf { it.trimStart().startsWith("{") }

        fun canRestore(event: AuditEventEntity, useBefore: Boolean = false): Boolean =
            event.entityType in RESTORABLE && stateOf(event, useBefore) != null
    }

    fun observe(type: String, id: Long): Flow<List<AuditEventEntity>> = db.audit().observeFor(type, id)

    /** A short human label of the entity ("Compound ADASDA"), used as the screen subtitle. */
    suspend fun label(type: String, id: Long): String = when (type) {
        TargetType.COMPOUND -> db.compounds().get(id)?.let { "Compound ${it.code.ifBlank { it.displayName }}" }
        TargetType.PHOTO -> db.photos().get(id)?.let { "Photo ${it.localDisplayName}" }
        TargetType.JOURNAL -> db.journalEntries().get(id)?.let { "Log entry “${it.summary.take(40)}”" }
        TargetType.SESSION -> db.sessions().get(id)?.let { "Session ${it.codeOverride ?: it.generatedCode}" }
        TargetType.PROJECT -> db.projects().get(id)?.let { "Project ${it.name}" }
        else -> null
    } ?: "${type.lowercase().replaceFirstChar { it.uppercase() }} #$id"

    suspend fun restore(event: AuditEventEntity, useBefore: Boolean = false): RestoreResult {
        val state = stateOf(event, useBefore) ?: return RestoreResult.Failed("This version has no stored state to restore.")
        return try {
            when (event.entityType) {
                TargetType.COMPOUND -> restoreCompound(event.entityId, state)
                TargetType.PHOTO -> restorePhoto(event.entityId, state)
                TargetType.JOURNAL -> restoreJournal(event.entityId, state)
                else -> RestoreResult.Failed("Restoring is not available for this item.")
            }
        } catch (e: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException.
            RestoreResult.Failed("This version could not be read.")
        }
    }

    private suspend fun restoreCompound(id: Long, state: String): RestoreResult {
        val target = history.json.decodeFromString(CompoundEntity.serializer(), state)
        val cur = db.compounds().get(id) ?: return RestoreResult.Failed("The compound no longer exists.")
        val next = target.copy(
            id = cur.id, projectId = cur.projectId, createdAt = cur.createdAt, deletedAt = cur.deletedAt,
            updatedAt = System.currentTimeMillis().coerceAtLeast(cur.updatedAt + 1),
        )
        if (next.copy(updatedAt = cur.updatedAt) == cur) return RestoreResult.NoChange
        db.withTransaction {
            db.compounds().update(next)
            history.audit(
                cur.projectId, TargetType.COMPOUND, id, AuditAction.RESTORE_VERSION,
                history.json.encodeToString(CompoundEntity.serializer(), cur),
                history.json.encodeToString(CompoundEntity.serializer(), next),
            )
        }
        return RestoreResult.Done
    }

    private suspend fun restoreJournal(id: Long, state: String): RestoreResult {
        val target = history.json.decodeFromString(JournalEntryEntity.serializer(), state)
        val cur = db.journalEntries().get(id) ?: return RestoreResult.Failed("The entry no longer exists.")
        if (!cur.isManual) return RestoreResult.Failed("Automatic entries cannot be edited.")
        val next = cur.copy(
            summary = target.summary, body = target.body, occurredAt = target.occurredAt,
            updatedAt = System.currentTimeMillis().coerceAtLeast(cur.updatedAt + 1),
        )
        if (next.copy(updatedAt = cur.updatedAt) == cur) return RestoreResult.NoChange
        db.withTransaction {
            db.journalEntries().update(next)
            history.audit(
                cur.projectId, TargetType.JOURNAL, id, AuditAction.RESTORE_VERSION,
                history.json.encodeToString(JournalEntryEntity.serializer(), cur),
                history.json.encodeToString(JournalEntryEntity.serializer(), next),
            )
        }
        return RestoreResult.Done
    }

    private suspend fun restorePhoto(id: Long, state: String): RestoreResult {
        // Edits are stored as {photo, values}; the creation event stores the bare photo row.
        val root = history.json.parseToJsonElement(state) as? JsonObject
            ?: return RestoreResult.Failed("This version could not be read.")
        val parsed: Pair<PhotoEntity, List<FieldValue>?> = if (root.containsKey("photo")) {
            val s = history.json.decodeFromString(PhotoRepository.Snapshot.serializer(), state)
            s.photo to s.values
        } else history.json.decodeFromString(PhotoEntity.serializer(), state) to null
        val (targetPhoto, targetValues) = parsed

        val cur = db.photos().get(id) ?: return RestoreResult.Failed("The photo no longer exists.")
        val curValues = photoRowsToValues(db.photos().values(id))
        val validCompound = targetPhoto.compoundId?.takeIf { db.compounds().get(it) != null }
        val fieldIds = db.fields().listFields(cur.projectId).map { it.id }.toSet()
        val newValues: List<FieldValue>? = targetValues?.filter { it.fieldId in fieldIds }

        // Identity (file, session, capture time, deletion state) always stays with the live row.
        val next = cur.copy(
            compoundId = validCompound, batchNumber = targetPhoto.batchNumber, generatedCode = targetPhoto.generatedCode,
            codeOverride = targetPhoto.codeOverride, note = targetPhoto.note, favorite = targetPhoto.favorite,
            updatedAt = System.currentTimeMillis().coerceAtLeast(cur.updatedAt + 1),
        )
        val sameRow = next.copy(updatedAt = cur.updatedAt) == cur
        val sameValues = newValues == null || newValues.toSet() == curValues.toSet()
        if (sameRow && sameValues) return RestoreResult.NoChange

        db.withTransaction {
            db.photos().update(next)
            if (newValues != null) db.photos().replaceValues(id, newValues.toPhotoRows(id))
            val after = newValues ?: curValues
            history.audit(
                cur.projectId, TargetType.PHOTO, id, AuditAction.RESTORE_VERSION,
                history.json.encodeToString(PhotoRepository.Snapshot.serializer(), PhotoRepository.Snapshot(cur, curValues)),
                history.json.encodeToString(PhotoRepository.Snapshot.serializer(), PhotoRepository.Snapshot(next, after)),
            )
        }
        return RestoreResult.Done
    }
}
