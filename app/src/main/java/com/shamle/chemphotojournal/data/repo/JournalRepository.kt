package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.history.ManualEntryText
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Event type of entries the user wrote by hand. */
const val MANUAL_EVENT = "MANUAL_ENTRY"

data class DayStats(val photos: Int = 0, val sessions: Int = 0, val compounds: Int = 0)

val JournalEntryEntity.isEdited: Boolean get() = isManual && updatedAt != createdAt

/** Local-time bounds [from, to] (inclusive, epoch ms) of a calendar day. */
fun dayBounds(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Pair<Long, Long> {
    val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    return from to to
}

/** The daily log: automatic entries written by other repositories plus manual, editable, back-datable ones. */
@Singleton
class JournalRepository @Inject constructor(
    private val db: AppDatabase,
    private val history: History,
) {
    fun observeDay(projectId: Long, day: LocalDate): Flow<List<JournalEntryEntity>> {
        val (from, to) = dayBounds(day)
        return db.journal().observeRange(projectId, from, to)
    }

    fun observeDayStats(projectId: Long, day: LocalDate): Flow<DayStats> {
        val (from, to) = dayBounds(day)
        val dao = db.journalEntries()
        return combine(
            dao.observePhotoCount(projectId, from, to),
            dao.observeSessionCount(projectId, from, to),
            dao.observeCompoundCount(projectId, from, to),
        ) { p, s, c -> DayStats(p, s, c) }
    }

    suspend fun get(id: Long) = db.journalEntries().get(id)

    private fun JournalEntryEntity.toJson() = history.json.encodeToString(JournalEntryEntity.serializer(), this)

    suspend fun addManual(projectId: Long, title: String, text: String, at: Long): Long {
        require(ManualEntryText.isValid(title, text)) { "Entry is empty" }
        val stored = ManualEntryText.build(title, text)
        val now = System.currentTimeMillis()
        val entity = JournalEntryEntity(
            projectId = projectId, eventType = MANUAL_EVENT, occurredAt = at, summary = stored.summary, body = stored.body,
            isManual = true, createdAt = now, updatedAt = now,
        )
        return db.withTransaction {
            val id = db.journal().insert(entity)
            history.audit(projectId, TargetType.JOURNAL, id, AuditAction.CREATE, null, entity.copy(id = id).toJson())
            id
        }
    }

    /** Edits a manual entry (text and/or date and time); the previous state is kept in the audit trail. */
    suspend fun updateManual(id: Long, title: String, text: String, at: Long): Boolean {
        val before = db.journalEntries().get(id) ?: return false
        if (!before.isManual || !ManualEntryText.isValid(title, text)) return false
        val stored = ManualEntryText.build(title, text)
        if (stored.summary == before.summary && stored.body == before.body && at == before.occurredAt) return false
        val after = before.copy(summary = stored.summary, body = stored.body, occurredAt = at, updatedAt = System.currentTimeMillis().coerceAtLeast(before.updatedAt + 1))
        db.withTransaction {
            db.journalEntries().update(after)
            history.audit(before.projectId, TargetType.JOURNAL, id, AuditAction.UPDATE, before.toJson(), after.toJson())
        }
        return true
    }

    suspend fun softDelete(id: Long) = setDeleted(id, System.currentTimeMillis(), AuditAction.DELETE)
    suspend fun restore(id: Long) = setDeleted(id, null, AuditAction.RESTORE)

    private suspend fun setDeleted(id: Long, at: Long?, action: String) {
        val e = db.journalEntries().get(id) ?: return
        db.withTransaction {
            db.journalEntries().update(e.copy(deletedAt = at))
            history.audit(e.projectId, TargetType.JOURNAL, id, action, null, null)
        }
    }
}
