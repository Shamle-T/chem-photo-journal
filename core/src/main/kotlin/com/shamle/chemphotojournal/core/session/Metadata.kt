package com.shamle.chemphotojournal.core.session

import com.shamle.chemphotojournal.core.model.FieldValue

/**
 * Metadata defaults chosen once for a capture session. New photos receive a *copy* of these
 * values (a snapshot), never a live link, so later edits to one photo or to the session
 * cannot silently change other photos.
 */
data class SessionDefaults(
    val compoundId: Long?,
    val batch: String?,
    val values: List<FieldValue>,
    val sharedNote: String?,
    val applyNoteToPhotos: Boolean,
    val generatedCode: String,
    val codeOverride: String?,
) {
    val effectiveCode: String get() = codeOverride?.takeIf { it.isNotBlank() } ?: generatedCode
}

/** The metadata stored on one photo. */
data class PhotoMetadata(
    val compoundId: Long?,
    val batch: String?,
    val values: List<FieldValue>,
    val note: String?,
    val generatedCode: String,
    val codeOverride: String?,
) {
    val effectiveCode: String get() = codeOverride?.takeIf { it.isNotBlank() } ?: generatedCode
    fun value(fieldId: Long): FieldValue? = values.firstOrNull { it.fieldId == fieldId }
}

object Snapshots {
    fun forNewPhoto(defaults: SessionDefaults): PhotoMetadata = PhotoMetadata(
        compoundId = defaults.compoundId,
        batch = defaults.batch,
        values = defaults.values.filterNot { it.isEmpty }.map { it.copy(optionIds = it.optionIds.toList()) },
        note = if (defaults.applyNoteToPhotos) defaults.sharedNote?.takeIf { it.isNotBlank() } else null,
        generatedCode = defaults.generatedCode,
        codeOverride = defaults.codeOverride,
    )
}

/** Operations on a single field used by per-photo edits and bulk edits. */
sealed interface FieldOp {
    val fieldId: Long
    /** Replace the whole value (single-select, number, text, boolean, or full multi-select set). */
    data class Set(val value: FieldValue) : FieldOp { override val fieldId get() = value.fieldId }
    data class Clear(override val fieldId: Long) : FieldOp
    /** Multi-select: add options, keeping the ones already present. */
    data class AddOptions(override val fieldId: Long, val optionIds: kotlin.collections.Set<Long>) : FieldOp
    /** Multi-select: remove options, keeping the rest. */
    data class RemoveOptions(override val fieldId: Long, val optionIds: kotlin.collections.Set<Long>) : FieldOp
}

/**
 * A partial edit. Only non-null members change; everything else on the photo is left alone,
 * which is what makes bulk edits safe.
 */
data class MetadataPatch(
    val compoundId: Change<Long?>? = null,
    val batch: Change<String?>? = null,
    val note: NoteChange? = null,
    val codeOverride: Change<String?>? = null,
    val fieldOps: List<FieldOp> = emptyList(),
) {
    data class Change<T>(val value: T)

    sealed interface NoteChange {
        data class Replace(val text: String?) : NoteChange
        /** Appends on a new line, keeping each photo's own note. */
        data class Append(val text: String) : NoteChange
    }

    val isEmpty: Boolean
        get() = compoundId == null && batch == null && note == null && codeOverride == null && fieldOps.isEmpty()
}

object MetadataEditor {

    fun apply(photo: PhotoMetadata, patch: MetadataPatch): PhotoMetadata {
        var values = photo.values
        for (op in patch.fieldOps) values = applyOp(values, op)
        val note = when (val n = patch.note) {
            null -> photo.note
            is MetadataPatch.NoteChange.Replace -> n.text?.takeIf { it.isNotBlank() }
            is MetadataPatch.NoteChange.Append ->
                if (photo.note.isNullOrBlank()) n.text else photo.note + "\n" + n.text
        }
        return photo.copy(
            compoundId = if (patch.compoundId != null) patch.compoundId.value else photo.compoundId,
            batch = if (patch.batch != null) patch.batch.value?.takeIf { it.isNotBlank() } else photo.batch,
            note = note,
            codeOverride = if (patch.codeOverride != null) patch.codeOverride.value?.takeIf { it.isNotBlank() } else photo.codeOverride,
            values = values,
        )
    }

    /** Bulk edit: the same patch on many photos, each keeping its unrelated metadata. */
    fun applyAll(photos: Map<Long, PhotoMetadata>, patch: MetadataPatch): Map<Long, PhotoMetadata> =
        photos.mapValues { (_, p) -> apply(p, patch) }

    private fun applyOp(values: List<FieldValue>, op: FieldOp): List<FieldValue> {
        val current = values.firstOrNull { it.fieldId == op.fieldId }
        val others = values.filterNot { it.fieldId == op.fieldId }
        val next: FieldValue? = when (op) {
            is FieldOp.Set -> op.value
            is FieldOp.Clear -> null
            is FieldOp.AddOptions -> {
                val ids = (current?.optionIds.orEmpty() + op.optionIds).distinct()
                FieldValue(op.fieldId, ids)
            }
            is FieldOp.RemoveOptions -> {
                val ids = current?.optionIds.orEmpty().filterNot { it in op.optionIds }
                FieldValue(op.fieldId, ids, current?.raw)
            }
        }
        return if (next == null || next.isEmpty) others else others + next
    }
}

/** What the user chose when editing session defaults after photos exist. */
enum class DefaultsChangeScope { FUTURE_ONLY, EXISTING_AND_FUTURE }

data class PropagationResult(
    val updated: Map<Long, PhotoMetadata>,
    /** Photos left unchanged for a field because the user had overridden it on that photo. */
    val skippedOverrides: Map<Long, List<String>>,
)

object DefaultsPropagation {

    /**
     * Applies the *difference* between old and new session defaults to existing photos.
     * A field is only updated on a photo whose value still equals the old session default,
     * so individual per-photo overrides are never overwritten.
     */
    fun propagate(
        old: SessionDefaults,
        new: SessionDefaults,
        photos: Map<Long, PhotoMetadata>,
        scope: DefaultsChangeScope,
    ): PropagationResult {
        if (scope == DefaultsChangeScope.FUTURE_ONLY) return PropagationResult(emptyMap(), emptyMap())
        val updated = mutableMapOf<Long, PhotoMetadata>()
        val skipped = mutableMapOf<Long, MutableList<String>>()
        val fieldIds = (old.values.map { it.fieldId } + new.values.map { it.fieldId }).toSet()

        for ((id, photo) in photos) {
            var p = photo
            fun skip(what: String) { skipped.getOrPut(id) { mutableListOf() } += what }

            if (old.compoundId != new.compoundId) {
                if (p.compoundId == old.compoundId) p = p.copy(compoundId = new.compoundId) else skip("compound")
            }
            if (old.batch.orEmpty() != new.batch.orEmpty()) {
                if (p.batch.orEmpty() == old.batch.orEmpty()) p = p.copy(batch = new.batch) else skip("batch")
            }
            if (old.generatedCode != new.generatedCode) {
                if (p.generatedCode == old.generatedCode) p = p.copy(generatedCode = new.generatedCode) else skip("code")
            }
            if (old.codeOverride.orEmpty() != new.codeOverride.orEmpty()) {
                if (p.codeOverride.orEmpty() == old.codeOverride.orEmpty()) p = p.copy(codeOverride = new.codeOverride) else skip("code override")
            }
            for (fid in fieldIds) {
                val o = old.values.firstOrNull { it.fieldId == fid } ?: FieldValue(fid)
                val n = new.values.firstOrNull { it.fieldId == fid } ?: FieldValue(fid)
                if (o.sameAs(n)) continue
                val current = p.value(fid) ?: FieldValue(fid)
                if (current.sameAs(o)) {
                    p = p.copy(values = p.values.filterNot { it.fieldId == fid } + listOfNotNull(n.takeUnless { it.isEmpty }))
                } else skip("field:$fid")
            }
            if (p != photo) updated[id] = p
        }
        return PropagationResult(updated, skipped)
    }
}

/**
 * Photos that kept at least one of their own values during propagation. The generated code is
 * derived data (it is recomputed from each photo's own metadata) so it is not counted by default.
 */
fun PropagationResult.skippedPhotoCount(ignore: kotlin.collections.Set<String> = setOf("code")): Int =
    skippedOverrides.count { (_, reasons) -> reasons.any { it !in ignore } }

/** Field ids whose value differs between two lists (order of selected options is ignored). */
fun changedFieldIds(before: List<com.shamle.chemphotojournal.core.model.FieldValue>, after: List<com.shamle.chemphotojournal.core.model.FieldValue>): kotlin.collections.Set<Long> {
    val ids = (before.map { it.fieldId } + after.map { it.fieldId }).toSet()
    return ids.filterTo(mutableSetOf()) { id ->
        val b = before.firstOrNull { it.fieldId == id }?.takeUnless { it.isEmpty }
        val a = after.firstOrNull { it.fieldId == id }?.takeUnless { it.isEmpty }
        when {
            b == null && a == null -> false
            b == null || a == null -> true
            else -> !b.sameAs(a)
        }
    }
}

/** Builds the patch that turns [before] into the edited form (used by per-photo editing). */
object PhotoEdits {
    fun patch(
        before: PhotoMetadata,
        compoundId: Long?,
        batch: String?,
        values: List<com.shamle.chemphotojournal.core.model.FieldValue>,
        note: String?,
        codeOverride: String?,
    ): MetadataPatch {
        val cleanBatch = batch?.trim()?.ifBlank { null }
        val cleanNote = note?.trim()?.ifBlank { null }
        val cleanOverride = codeOverride?.trim()?.ifBlank { null }
        val ops = changedFieldIds(before.values, values).map { id ->
            val v = values.firstOrNull { it.fieldId == id }?.takeUnless { it.isEmpty }
            if (v == null) FieldOp.Clear(id) else FieldOp.Set(v)
        }
        return MetadataPatch(
            compoundId = if (compoundId != before.compoundId) MetadataPatch.Change(compoundId) else null,
            batch = if (cleanBatch != before.batch?.ifBlank { null }) MetadataPatch.Change(cleanBatch) else null,
            note = if (cleanNote != before.note?.ifBlank { null }) MetadataPatch.NoteChange.Replace(cleanNote) else null,
            codeOverride = if (cleanOverride != before.codeOverride?.ifBlank { null }) MetadataPatch.Change(cleanOverride) else null,
            fieldOps = ops,
        )
    }

    /** True when the generated code may change: compound, batch or any parameter changed. */
    fun affectsCode(before: PhotoMetadata, after: PhotoMetadata): Boolean =
        before.compoundId != after.compoundId || before.batch.orEmpty() != after.batch.orEmpty() ||
            changedFieldIds(before.values, after.values).isNotEmpty()
}
