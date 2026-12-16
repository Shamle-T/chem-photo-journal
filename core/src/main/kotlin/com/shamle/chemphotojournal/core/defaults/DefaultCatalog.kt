package com.shamle.chemphotojournal.core.defaults

import com.shamle.chemphotojournal.core.codegen.CodeTemplate
import com.shamle.chemphotojournal.core.model.FieldCategory
import com.shamle.chemphotojournal.core.model.FieldDataType

/**
 * Starter parameters for a new project. These are only seed data: the user can rename,
 * recode, reorder, add and deactivate everything in Settings.
 *
 * Only mappings confirmed in the specification carry a short code. Unconfirmed codes (for
 * example RPM 3000 / 5000) are deliberately left empty rather than invented.
 */
object DefaultCatalog {

    data class SeedOption(val label: String, val code: String? = null)

    data class SeedField(
        val key: String,
        val displayName: String,
        val category: FieldCategory,
        val dataType: FieldDataType,
        val unit: String? = null,
        val options: List<SeedOption> = emptyList(),
    )

    const val TEMPLATE = CodeTemplate.DEFAULT

    val fields: List<SeedField> = listOf(
        SeedField("direction", "Rotation direction", FieldCategory.ROTATION_DIRECTION, FieldDataType.SINGLE_SELECT,
            options = listOf(SeedOption("Clockwise", "CW"), SeedOption("Anticlockwise", "AW"))),
        SeedField("rpm", "RPM", FieldCategory.RPM, FieldDataType.SINGLE_SELECT, unit = "RPM",
            options = listOf(SeedOption("3000"), SeedOption("5000"), SeedOption("7000", "7"))),
        SeedField("position", "Reaction position", FieldCategory.REACTION_POSITION, FieldDataType.SINGLE_SELECT,
            options = listOf(SeedOption("North", "N"), SeedOption("South", "S"), SeedOption("East", "E"), SeedOption("West", "W"))),
        SeedField("time", "Processing time", FieldCategory.PROCESSING_TIME, FieldDataType.SINGLE_SELECT, unit = "min",
            options = listOf(SeedOption("10 min", "A"), SeedOption("20 min", "V"), SeedOption("40 min", "C"))),
        SeedField("mode", "Operating mode", FieldCategory.OPERATING_MODE, FieldDataType.SINGLE_SELECT,
            options = listOf(SeedOption("Confined", "1"), SeedOption("Continuous", "2"))),
        SeedField("solvent", "Solvent", FieldCategory.SOLVENT, FieldDataType.SINGLE_SELECT),
        SeedField("state", "Process / state", FieldCategory.PROCESS_STATE, FieldDataType.MULTI_SELECT,
            options = listOf(
                "Reaction start", "After reaction", "Waiting 1 hour", "Waiting 1 day", "Transferred",
                "Acidic transfer/work-up", "Recrystallized", "Sent for NMR", "Final product",
            ).map { SeedOption(it) }),
        SeedField("result", "Result / status", FieldCategory.RESULT_STATUS, FieldDataType.SINGLE_SELECT,
            options = listOf(SeedOption("Successful"), SeedOption("Failed"))),
        SeedField("tags", "Tags", FieldCategory.CUSTOM, FieldDataType.MULTI_SELECT),
        // Component abbreviations used to build compound codes. Labels other than DA are
        // left as the abbreviation until the user confirms what they stand for.
        SeedField("components", "Component codes", FieldCategory.COMPOUND_IDENTITY, FieldDataType.MULTI_SELECT,
            options = listOf(
                SeedOption("ADA", "ADA"), SeedOption("ADAS", "ADAS"), SeedOption("Dimethyl amino", "DA"),
                SeedOption("BMO", "BMO"), SeedOption("BOH", "BOH"), SeedOption("ANA", "ANA"),
            )),
    )
}
