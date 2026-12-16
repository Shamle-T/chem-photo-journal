package com.shamle.chemphotojournal.data.repo

import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.data.db.FieldDefinitionEntity
import com.shamle.chemphotojournal.data.db.FieldOptionEntity
import com.shamle.chemphotojournal.data.db.PhotoFieldValueEntity
import com.shamle.chemphotojournal.data.db.SessionFieldValueEntity

fun FieldOptionEntity.toModel() = FieldOption(id, fieldId, label, code, sortOrder, active)

fun buildFieldModels(fields: List<FieldDefinitionEntity>, options: List<FieldOptionEntity>): List<FieldDefinition> {
    val byField = options.groupBy { it.fieldId }
    return fields.sortedWith(compareBy({ it.sortOrder }, { it.id })).map { f ->
        FieldDefinition(
            id = f.id, key = f.key, displayName = f.displayName, category = f.category, dataType = f.dataType,
            unit = f.unit, shortCode = f.shortCode, sortOrder = f.sortOrder, active = f.active,
            options = byField[f.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id })).map { it.toModel() },
        )
    }
}

/** Rows (one per selected option, or one raw value) → one FieldValue per field. */
fun sessionRowsToValues(rows: List<SessionFieldValueEntity>): List<FieldValue> =
    rows.groupBy { it.fieldId }.map { (fid, r) -> FieldValue(fid, r.mapNotNull { it.optionId }, r.firstNotNullOfOrNull { it.rawValue }) }

fun photoRowsToValues(rows: List<PhotoFieldValueEntity>): List<FieldValue> =
    rows.groupBy { it.fieldId }.map { (fid, r) -> FieldValue(fid, r.mapNotNull { it.optionId }, r.firstNotNullOfOrNull { it.rawValue }) }

fun List<FieldValue>.toSessionRows(sessionId: Long): List<SessionFieldValueEntity> = flatMap { v ->
    if (v.optionIds.isNotEmpty()) v.optionIds.map { SessionFieldValueEntity(sessionId = sessionId, fieldId = v.fieldId, optionId = it) }
    else v.raw?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(SessionFieldValueEntity(sessionId = sessionId, fieldId = v.fieldId, rawValue = it)) } ?: emptyList()
}

fun List<FieldValue>.toPhotoRows(photoId: Long): List<PhotoFieldValueEntity> = flatMap { v ->
    if (v.optionIds.isNotEmpty()) v.optionIds.map { PhotoFieldValueEntity(photoId = photoId, fieldId = v.fieldId, optionId = it) }
    else v.raw?.trim()?.takeIf { it.isNotEmpty() }?.let { listOf(PhotoFieldValueEntity(photoId = photoId, fieldId = v.fieldId, rawValue = it)) } ?: emptyList()
}

/** "CW · 7000 RPM · 20 min" — compact summary used on cards and in the daily log. */
fun summarize(fields: List<FieldDefinition>, values: List<FieldValue>, max: Int = 6): String {
    val byId = values.associateBy { it.fieldId }
    return fields.filter { it.active }.mapNotNull { f ->
        val v = byId[f.id] ?: return@mapNotNull null
        val labels = v.optionIds.mapNotNull { f.option(it) }.map { o ->
            if (f.unit != null && o.label.all { c -> c.isDigit() }) "${o.label} ${f.unit}" else o.label
        }
        when {
            labels.isNotEmpty() -> labels.joinToString(", ")
            !v.raw.isNullOrBlank() -> listOfNotNull(v.raw, f.unit).joinToString(" ")
            else -> null
        }
    }.take(max).joinToString(" · ")
}
