package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.codegen.CodeContext
import com.shamle.chemphotojournal.core.codegen.CodeGenerator
import com.shamle.chemphotojournal.core.codegen.CodeResult
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.MetadataEditor
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.core.session.SessionDefaults
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.CaptureSessionEntity
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/** What the user picked on the Capture Setup screen. */
data class SessionDraft(
    val compoundId: Long?,
    val batch: String?,
    val values: List<FieldValue>,
    val sharedNote: String?,
    val applyNoteToPhotos: Boolean,
    val codeOverride: String?,
)

data class SessionDetails(
    val session: CaptureSessionEntity,
    val compound: CompoundEntity?,
    val fields: List<FieldDefinition>,
    val values: List<FieldValue>,
) {
    val code: String get() = session.codeOverride?.takeIf { it.isNotBlank() } ?: session.generatedCode
    val isOpen: Boolean get() = session.endedAt == null
    val summary: String get() = summarize(fields, values)
}

@Singleton
class SessionRepository @Inject constructor(
    private val db: AppDatabase,
    private val fields: FieldRepository,
    private val history: History,
) {
    fun generateCode(template: String, compound: CompoundEntity?, batch: String?, fieldList: List<FieldDefinition>, values: List<FieldValue>): CodeResult =
        CodeGenerator.generate(template, CodeContext(compound?.code, batch, fieldList, values))

    suspend fun start(projectId: Long, draft: SessionDraft): Long {
        val project = db.projects().get(projectId) ?: error("Project $projectId missing")
        val compound = draft.compoundId?.let { db.compounds().get(it) }
        val fieldList = fields.listFields(projectId)
        val code = generateCode(project.namingTemplate, compound, draft.batch, fieldList, draft.values).code
        val now = System.currentTimeMillis()
        return db.withTransaction {
            val id = db.sessions().insert(
                CaptureSessionEntity(
                    projectId = projectId, compoundId = draft.compoundId, batchNumber = draft.batch?.trim()?.ifBlank { null },
                    generatedCode = code, codeOverride = draft.codeOverride?.trim()?.ifBlank { null },
                    sharedNote = draft.sharedNote?.trim()?.ifBlank { null }, applyNoteToPhotos = draft.applyNoteToPhotos,
                    startedAt = now, createdAt = now, updatedAt = now,
                )
            )
            db.sessions().replaceValues(id, draft.values.toSessionRows(id))
            val label = draft.codeOverride?.ifBlank { null } ?: code.ifBlank { compound?.displayName ?: "Untitled" }
            history.journal(projectId, JournalEvent.SESSION_STARTED, "$label — session started", TargetType.SESSION, id,
                body = summarize(fieldList, draft.values))
            id
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(sessionId: Long): Flow<SessionDetails?> = db.sessions().observe(sessionId).flatMapLatest { s ->
        if (s == null) flowOf(null)
        else combine(fields.observeFields(s.projectId), db.sessions().observeValues(sessionId), db.compounds().observeActive(s.projectId)) { f, v, c ->
            SessionDetails(s, s.compoundId?.let { id -> c.firstOrNull { it.id == id } ?: db.compounds().get(id) }, f, sessionRowsToValues(v))
        }
    }

    fun observeRecent(projectId: Long, limit: Int = 10) = db.sessions().observeRecent(projectId, limit)
    fun observeOpen(projectId: Long) = db.sessions().observeOpen(projectId)
    fun observeSummaries(projectId: Long, limit: Int = 8) = db.sessions().observeSummaries(projectId, limit)

    suspend fun defaults(sessionId: Long): SessionDefaults? {
        val s = db.sessions().get(sessionId) ?: return null
        return SessionDefaults(
            compoundId = s.compoundId, batch = s.batchNumber, values = sessionRowsToValues(db.sessions().values(sessionId)),
            sharedNote = s.sharedNote, applyNoteToPhotos = s.applyNoteToPhotos,
            generatedCode = s.generatedCode, codeOverride = s.codeOverride,
        )
    }

    suspend fun draftFrom(sessionId: Long): SessionDraft? = defaults(sessionId)?.let {
        SessionDraft(it.compoundId, it.batch, it.values, it.sharedNote, it.applyNoteToPhotos, null)
    }

    suspend fun finish(sessionId: Long) {
        val s = db.sessions().get(sessionId) ?: return
        if (s.endedAt != null) return
        val now = System.currentTimeMillis()
        val count = db.photos().countForSession(sessionId)
        val fieldList = fields.listFields(s.projectId)
        val values = sessionRowsToValues(db.sessions().values(sessionId))
        val compound = s.compoundId?.let { db.compounds().get(it) }
        val label = s.codeOverride ?: s.generatedCode.ifBlank { compound?.displayName ?: "Untitled" }
        db.withTransaction {
            db.sessions().update(s.copy(endedAt = now, updatedAt = now))
            history.journal(
                s.projectId, JournalEvent.SESSION_FINISHED,
                "$label — $count photo${if (count == 1) "" else "s"} captured", TargetType.SESSION, sessionId,
                body = summarize(fieldList, values),
            )
        }
    }

    /**
     * Changes the shared session note. Future photos always get the new note; when
     * [alsoAppendToExisting] is true it is appended to each existing photo's own note,
     * leaving whatever the user wrote on individual photos intact.
     */
    suspend fun updateSharedNote(sessionId: Long, note: String?, applyToFuture: Boolean, alsoAppendToExisting: Boolean) {
        val s = db.sessions().get(sessionId) ?: return
        val now = System.currentTimeMillis()
        val clean = note?.trim()?.ifBlank { null }
        db.withTransaction {
            db.sessions().update(s.copy(sharedNote = clean, applyNoteToPhotos = applyToFuture, updatedAt = now))
            history.audit(s.projectId, TargetType.SESSION, sessionId, AuditAction.UPDATE, s.sharedNote, clean)
            if (alsoAppendToExisting && clean != null) {
                val photoIds = db.photos().observeForSessionOnce(sessionId)
                for (p in photoIds) {
                    val patched = MetadataEditor.apply(p.toMetadata(emptyList()), MetadataPatch(note = MetadataPatch.NoteChange.Append(clean)))
                    db.photos().update(p.copy(note = patched.note, updatedAt = now))
                    history.audit(s.projectId, TargetType.PHOTO, p.id, AuditAction.UPDATE, p.note, patched.note)
                }
            }
            if (clean != null && clean != s.sharedNote) {
                history.journal(s.projectId, JournalEvent.NOTE_ADDED, "Note added — \"${clean.take(80)}\"", TargetType.SESSION, sessionId)
            }
        }
    }
}
