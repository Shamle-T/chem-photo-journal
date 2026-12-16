package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.CaptureSessionEntity
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

data class RecycleContents(
    val photos: List<PhotoEntity> = emptyList(),
    val compounds: List<CompoundEntity> = emptyList(),
    val sessions: List<CaptureSessionEntity> = emptyList(),
    val journal: List<JournalEntryEntity> = emptyList(),
) {
    val total: Int get() = photos.size + compounds.size + sessions.size + journal.size
}

/**
 * Recycle bin: restore soft-deleted rows or remove them for good. Database rows only; deleting the
 * image file from the Gallery is [com.shamle.chemphotojournal.data.media.AlbumStore.deleteFiles], and a
 * photo row is purged only after its file is gone. Audit events are never deleted: a PURGE event keeps
 * the final state.
 */
@Singleton
class RecycleRepository @Inject constructor(
    private val db: AppDatabase,
    private val history: History,
    private val photos: PhotoRepository,
    private val compounds: CompoundRepository,
    private val journal: JournalRepository,
) {
    fun observe(projectId: Long): Flow<RecycleContents> {
        val dao = db.recycle()
        return combine(
            dao.observePhotos(projectId), dao.observeCompounds(projectId),
            dao.observeSessions(projectId), dao.observeJournal(projectId),
        ) { p, c, s, j -> RecycleContents(p, c, s, j) }
    }

    suspend fun getPhoto(id: Long) = db.photos().get(id)

    suspend fun restorePhoto(id: Long) = photos.restore(id)
    suspend fun restoreCompound(id: Long) = compounds.restore(id)
    suspend fun restoreJournal(id: Long) = journal.restore(id)

    suspend fun restoreSession(id: Long) {
        val s = db.sessions().get(id) ?: return
        db.withTransaction {
            db.sessions().update(s.copy(deletedAt = null, updatedAt = System.currentTimeMillis()))
            history.audit(s.projectId, TargetType.SESSION, id, AuditAction.RESTORE, null, null)
        }
    }

    /** Removes photo rows (field values and upload records cascade). Call only after the files are gone. */
    suspend fun purgePhotos(ids: Collection<Long>) {
        for (id in ids) {
            val p = db.photos().get(id) ?: continue
            if (p.deletedAt == null) continue // never purge a photo that was restored in the meantime
            val values = photoRowsToValues(db.photos().values(id))
            db.withTransaction {
                history.audit(
                    p.projectId, TargetType.PHOTO, id, AuditAction.PURGE,
                    history.json.encodeToString(PhotoRepository.Snapshot.serializer(), PhotoRepository.Snapshot(p, values)), null,
                )
                db.recycle().purgePhoto(id)
            }
        }
    }

    /** Photos keep their stored code/batch snapshot; only their link to the compound is cleared. */
    suspend fun purgeCompound(id: Long) {
        val c = db.compounds().get(id) ?: return
        if (c.deletedAt == null) return
        db.withTransaction {
            history.audit(c.projectId, TargetType.COMPOUND, id, AuditAction.PURGE,
                history.json.encodeToString(CompoundEntity.serializer(), c), null)
            db.recycle().purgeCompound(id)
        }
    }

    /** Photos of the session stay in the album and keep their metadata; only the session row goes. */
    suspend fun purgeSession(id: Long) {
        val s = db.sessions().get(id) ?: return
        if (s.deletedAt == null) return
        db.withTransaction {
            history.audit(s.projectId, TargetType.SESSION, id, AuditAction.PURGE,
                history.json.encodeToString(CaptureSessionEntity.serializer(), s), null)
            db.recycle().purgeSession(id)
        }
    }

    suspend fun purgeJournal(id: Long) {
        val e = db.journalEntries().get(id) ?: return
        if (e.deletedAt == null) return
        db.withTransaction {
            history.audit(e.projectId, TargetType.JOURNAL, id, AuditAction.PURGE,
                history.json.encodeToString(JournalEntryEntity.serializer(), e), null)
            db.recycle().purgeJournal(id)
        }
    }

    /** Everything except photos (which need their files removed first). */
    suspend fun purgeNonPhotos(contents: RecycleContents) {
        contents.compounds.forEach { purgeCompound(it.id) }
        contents.sessions.forEach { purgeSession(it.id) }
        contents.journal.forEach { purgeJournal(it.id) }
    }
}
