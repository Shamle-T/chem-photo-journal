package com.shamle.chemphotojournal.data.repo

import com.shamle.chemphotojournal.core.codegen.CodeContext
import com.shamle.chemphotojournal.core.codegen.CodeGenerator
import com.shamle.chemphotojournal.core.codegen.CodeResult
import com.shamle.chemphotojournal.core.codegen.CodeTemplate
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.PhotoMetadata
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.TargetType

/** Renders the project's naming template for one compound/batch/parameter combination. */
internal suspend fun generateProjectCode(
    db: AppDatabase, fields: FieldRepository, projectId: Long, compoundId: Long?, batch: String?, values: List<FieldValue>,
): CodeResult {
    val template = db.projects().get(projectId)?.namingTemplate ?: CodeTemplate.DEFAULT
    val compound = compoundId?.let { db.compounds().get(it) }
    return CodeGenerator.generate(template, CodeContext(compound?.code, batch, fields.listFields(projectId), values))
}

/** Writes a photo's metadata and its field rows, with an audit event holding before/after snapshots. Call inside a transaction. */
internal suspend fun writePhotoMetadata(db: AppDatabase, history: History, p: PhotoEntity, meta: PhotoMetadata, now: Long) {
    val updated = p.copy(
        compoundId = meta.compoundId, batchNumber = meta.batch, note = meta.note,
        generatedCode = meta.generatedCode, codeOverride = meta.codeOverride, updatedAt = now,
    )
    val beforeValues = photoRowsToValues(db.photos().values(p.id))
    db.photos().update(updated)
    db.photos().replaceValues(p.id, meta.values.toPhotoRows(p.id))
    history.audit(
        p.projectId, TargetType.PHOTO, p.id, AuditAction.UPDATE,
        history.json.encodeToString(PhotoRepository.Snapshot.serializer(), PhotoRepository.Snapshot(p, beforeValues)),
        history.json.encodeToString(PhotoRepository.Snapshot.serializer(), PhotoRepository.Snapshot(updated, meta.values)),
    )
}
