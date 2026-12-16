package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.MetadataEditor
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.core.session.PhotoEdits
import com.shamle.chemphotojournal.core.codegen.CodeResult
import com.shamle.chemphotojournal.core.session.PhotoMetadata
import com.shamle.chemphotojournal.core.session.Snapshots
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.PhotoDao
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

data class PhotoDetails(
    val photo: PhotoEntity,
    val compound: CompoundEntity?,
    val fields: List<FieldDefinition>,
    val values: List<FieldValue>,
) {
    val code: String get() = photo.codeOverride?.takeIf { it.isNotBlank() } ?: photo.generatedCode
}

fun PhotoEntity.toMetadata(values: List<FieldValue>) =
    PhotoMetadata(compoundId, batchNumber, values, note, generatedCode, codeOverride)

suspend fun PhotoDao.observeForSessionOnce(sessionId: Long): List<PhotoEntity> = observeForSession(sessionId).first()

@Singleton
class PhotoRepository @Inject constructor(
    private val db: AppDatabase,
    private val sessions: SessionRepository,
    private val fields: FieldRepository,
    private val history: History,
) {
    fun observeForSession(sessionId: Long) = db.photos().observeForSession(sessionId)
    fun observeSince(projectId: Long, from: Long) = db.photos().observeSince(projectId, from)
    fun observeAll(projectId: Long) = db.photos().observeAll(projectId)
    suspend fun countForSession(sessionId: Long) = db.photos().countForSession(sessionId)

    /** Records a photo that was just written to the album, copying the session's defaults onto it. */
    suspend fun addCaptured(
        sessionId: Long, uri: String, displayName: String, capturedAt: Long, width: Int?, height: Int?,
    ): Long {
        val session = db.sessions().get(sessionId) ?: error("Session $sessionId missing")
        val defaults = sessions.defaults(sessionId) ?: error("Session $sessionId missing")
        val meta = Snapshots.forNewPhoto(defaults)
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val entity = PhotoEntity(
                projectId = session.projectId, sessionId = sessionId, compoundId = meta.compoundId,
                mediaStoreUri = uri, localDisplayName = displayName, capturedAt = capturedAt, importedAt = now,
                width = width, height = height, batchNumber = meta.batch, generatedCode = meta.generatedCode,
                codeOverride = meta.codeOverride, note = meta.note, createdAt = now, updatedAt = now,
            )
            val id = db.photos().insert(entity)
            db.photos().replaceValues(id, meta.values.toPhotoRows(id))
            history.audit(session.projectId, TargetType.PHOTO, id, AuditAction.CREATE, null,
                history.json.encodeToString(PhotoEntity.serializer(), entity.copy(id = id)))
            id
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeDetails(photoId: Long): Flow<PhotoDetails?> = db.photos().observe(photoId).flatMapLatest { p ->
        if (p == null) flowOf(null)
        else combine(fields.observeFields(p.projectId), db.photos().observeValues(photoId)) { f, v ->
            PhotoDetails(p, p.compoundId?.let { db.compounds().get(it) }, f, photoRowsToValues(v))
        }
    }

    /**
     * Applies a partial edit to one or many photos; unrelated metadata is preserved. When the
     * compound, batch or a parameter changes, the photo's generated code is re-rendered from the
     * project template (a manual code override still wins). Returns the previous state for Undo.
     */
    suspend fun applyPatch(photoIds: Collection<Long>, patch: MetadataPatch): Map<Long, PhotoMetadata> {
        if (patch.isEmpty) return emptyMap()
        val previous = mutableMapOf<Long, PhotoMetadata>()
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (id in photoIds) {
                val p = db.photos().get(id) ?: continue
                val before = p.toMetadata(photoRowsToValues(db.photos().values(id)))
                var after = MetadataEditor.apply(before, patch)
                if (PhotoEdits.affectsCode(before, after)) {
                    after = after.copy(generatedCode = generateProjectCode(db, fields, p.projectId, after.compoundId, after.batch, after.values).code)
                }
                if (after == before) continue
                previous[id] = before
                writePhotoMetadata(db, history, p, after, now)
            }
        }
        return previous
    }

    /** Restores metadata captured by [applyPatch] (short-term Undo). */
    suspend fun restoreMetadata(previous: Map<Long, PhotoMetadata>) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            for ((id, meta) in previous) {
                val p = db.photos().get(id) ?: continue
                writePhotoMetadata(db, history, p, meta, now)
            }
        }
    }

    /** Live preview of the code a photo would get with these values (used by the photo editor). */
    suspend fun previewCode(projectId: Long, compoundId: Long?, batch: String?, values: List<FieldValue>): CodeResult =
        generateProjectCode(db, fields, projectId, compoundId, batch, values)

    /**
     * Moves photos into another session of the same project. Only the session link changes; each
     * photo keeps its own metadata. Returns the previous session of every moved photo for Undo.
     */
    suspend fun moveToSession(photoIds: Collection<Long>, targetSessionId: Long): Map<Long, Long?> {
        val target = db.sessions().get(targetSessionId) ?: return emptyMap()
        val previous = mutableMapOf<Long, Long?>()
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (p in db.capture().photosByIds(photoIds.toList())) {
                if (p.sessionId == targetSessionId || p.projectId != target.projectId) continue
                previous[p.id] = p.sessionId
                db.photos().update(p.copy(sessionId = targetSessionId, updatedAt = now))
                history.audit(p.projectId, TargetType.PHOTO, p.id, AuditAction.UPDATE, "sessionId=${p.sessionId}", "sessionId=$targetSessionId")
            }
        }
        return previous
    }

    /** Undo for [moveToSession]. */
    suspend fun restoreSessions(previous: Map<Long, Long?>) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            for ((id, sessionId) in previous) {
                val p = db.photos().get(id) ?: continue
                db.photos().update(p.copy(sessionId = sessionId, updatedAt = now))
                history.audit(p.projectId, TargetType.PHOTO, p.id, AuditAction.UPDATE, "sessionId=${p.sessionId}", "sessionId=$sessionId")
            }
        }
    }

    /** Soft-deletes several photos; returns the ids that were actually moved to the recycle bin. */
    suspend fun softDeleteAll(photoIds: Collection<Long>): List<Long> {
        val now = System.currentTimeMillis()
        val done = mutableListOf<Long>()
        db.withTransaction {
            for (p in db.capture().photosByIds(photoIds.toList())) {
                if (p.deletedAt != null) continue
                db.photos().update(p.copy(deletedAt = now, updatedAt = now))
                history.audit(p.projectId, TargetType.PHOTO, p.id, AuditAction.DELETE, null, null)
                done += p.id
            }
        }
        return done
    }

    suspend fun restoreAll(photoIds: Collection<Long>) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            for (p in db.capture().photosByIds(photoIds.toList())) {
                if (p.deletedAt == null) continue
                db.photos().update(p.copy(deletedAt = null, updatedAt = now))
                history.audit(p.projectId, TargetType.PHOTO, p.id, AuditAction.RESTORE, null, null)
            }
        }
    }

    suspend fun setFavorite(photoId: Long, favorite: Boolean) {
        val p = db.photos().get(photoId) ?: return
        db.withTransaction {
            db.photos().update(p.copy(favorite = favorite, updatedAt = System.currentTimeMillis()))
            history.audit(p.projectId, TargetType.PHOTO, photoId, AuditAction.UPDATE, "favorite=${p.favorite}", "favorite=$favorite")
        }
    }

    suspend fun softDelete(photoId: Long) = setDeleted(photoId, System.currentTimeMillis(), AuditAction.DELETE)
    suspend fun restore(photoId: Long) = setDeleted(photoId, null, AuditAction.RESTORE)

    private suspend fun setDeleted(photoId: Long, at: Long?, action: String) {
        val p = db.photos().get(photoId) ?: return
        db.withTransaction {
            db.photos().update(p.copy(deletedAt = at, updatedAt = System.currentTimeMillis()))
            history.audit(p.projectId, TargetType.PHOTO, photoId, action, null, null)
        }
    }

    @kotlinx.serialization.Serializable
    data class Snapshot(val photo: PhotoEntity, val values: List<FieldValue>)
}
