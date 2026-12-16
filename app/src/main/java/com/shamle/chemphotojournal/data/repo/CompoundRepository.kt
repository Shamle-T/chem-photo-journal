package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.TargetType
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CompoundRepository @Inject constructor(
    private val db: AppDatabase,
    private val history: History,
) {
    fun observeWithStats(projectId: Long) = db.compounds().observeWithStats(projectId)
    fun observeActive(projectId: Long) = db.compounds().observeActive(projectId)
    suspend fun get(id: Long) = db.compounds().get(id)

    suspend fun create(projectId: Long, name: String, code: String, notes: String?): Long {
        val now = System.currentTimeMillis()
        val entity = CompoundEntity(
            projectId = projectId, displayName = name.trim().ifBlank { code.trim() }, code = code.trim(),
            notes = notes?.trim()?.ifBlank { null }, createdAt = now, updatedAt = now,
        )
        return db.withTransaction {
            val id = db.compounds().insert(entity)
            history.audit(projectId, TargetType.COMPOUND, id, AuditAction.CREATE, null,
                history.json.encodeToString(CompoundEntity.serializer(), entity.copy(id = id)))
            history.journal(projectId, JournalEvent.COMPOUND_CREATED, "Compound ${entity.code.ifBlank { entity.displayName }} added", TargetType.COMPOUND, id)
            id
        }
    }

    suspend fun update(compound: CompoundEntity) {
        val before = db.compounds().get(compound.id) ?: return
        val after = compound.copy(
            displayName = compound.displayName.trim().ifBlank { compound.code.trim() }, code = compound.code.trim(),
            notes = compound.notes?.trim()?.ifBlank { null }, updatedAt = System.currentTimeMillis(),
        )
        db.withTransaction {
            db.compounds().update(after)
            history.audit(before.projectId, TargetType.COMPOUND, before.id, AuditAction.UPDATE,
                history.json.encodeToString(CompoundEntity.serializer(), before),
                history.json.encodeToString(CompoundEntity.serializer(), after))
        }
    }

    /** Moves to the recycle bin; photos keep their link and stay visible. */
    suspend fun softDelete(id: Long) = setDeleted(id, System.currentTimeMillis(), AuditAction.DELETE)
    suspend fun restore(id: Long) = setDeleted(id, null, AuditAction.RESTORE)

    private suspend fun setDeleted(id: Long, at: Long?, action: String) {
        val before = db.compounds().get(id) ?: return
        db.withTransaction {
            db.compounds().update(before.copy(deletedAt = at, updatedAt = System.currentTimeMillis()))
            history.audit(before.projectId, TargetType.COMPOUND, id, action, null, null)
        }
    }
}
