package com.shamle.chemphotojournal.core.model

import kotlinx.serialization.Serializable

/** How a user-defined field stores its value. */
@Serializable
enum class FieldDataType { SINGLE_SELECT, MULTI_SELECT, NUMBER, TEXT, BOOLEAN;

    val isSelect: Boolean get() = this == SINGLE_SELECT || this == MULTI_SELECT
}

/**
 * Broad grouping used for ordering and icons in the UI. Categories are hints only: users can
 * create any number of fields in any category, including [CUSTOM].
 */
@Serializable
enum class FieldCategory(val label: String) {
    COMPOUND_IDENTITY("Compound identity"),
    BATCH("Batch"),
    ROTATION_DIRECTION("Rotation direction"),
    RPM("RPM"),
    REACTION_POSITION("Reaction position"),
    PROCESSING_TIME("Processing time"),
    OPERATING_MODE("Operating mode"),
    SOLVENT("Solvent"),
    PROCESS_STATE("Process / state"),
    RESULT_STATUS("Result / status"),
    CUSTOM("Custom"),
}

/** A selectable value of a select-type field, e.g. "Clockwise" with code "CW". */
@Serializable
data class FieldOption(
    val id: Long,
    val fieldId: Long,
    val label: String,
    /** Short code used by the code generator; null when no code has been confirmed yet. */
    val code: String? = null,
    val sortOrder: Int = 0,
    val active: Boolean = true,
)

/** A user-editable parameter/tag definition. */
@Serializable
data class FieldDefinition(
    val id: Long,
    /** Stable key referenced from the naming template, e.g. `direction` for `{direction}`. */
    val key: String,
    val displayName: String,
    val category: FieldCategory,
    val dataType: FieldDataType,
    val unit: String? = null,
    /** Code emitted for BOOLEAN fields when true (and optional prefix for others in future). */
    val shortCode: String? = null,
    val sortOrder: Int = 0,
    val active: Boolean = true,
    val options: List<FieldOption> = emptyList(),
) {
    fun option(id: Long): FieldOption? = options.firstOrNull { it.id == id }
}

/**
 * The value a session or photo holds for one field. Select fields use [optionIds]
 * (one id for single-select); other types use [raw].
 */
@Serializable
data class FieldValue(
    val fieldId: Long,
    val optionIds: List<Long> = emptyList(),
    val raw: String? = null,
) {
    val isEmpty: Boolean get() = optionIds.isEmpty() && raw.isNullOrBlank()

    /** Same meaning regardless of the order options were picked in. */
    fun sameAs(other: FieldValue?): Boolean =
        other != null && fieldId == other.fieldId &&
            optionIds.toSet() == other.optionIds.toSet() &&
            (raw?.trim().orEmpty()) == (other.raw?.trim().orEmpty())
}

/** Human-readable text for a value, used for chips, search and the daily log. */
fun FieldValue.describe(field: FieldDefinition): String = when {
    field.dataType.isSelect -> optionIds.mapNotNull { field.option(it)?.label }.joinToString(", ")
    field.dataType == FieldDataType.BOOLEAN ->
        if (raw.toBoolean()) field.displayName else ""
    field.unit.isNullOrBlank() -> raw.orEmpty()
    raw.isNullOrBlank() -> ""
    else -> "$raw ${field.unit}"
}
