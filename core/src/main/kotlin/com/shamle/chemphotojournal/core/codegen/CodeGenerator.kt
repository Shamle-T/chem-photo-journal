package com.shamle.chemphotojournal.core.codegen

import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue

/**
 * A parsed naming template such as `{compound}-{direction}{rpm}-{position}{time}{mode}`.
 *
 * Tokens are `{key}` where key is either a reserved token ([COMPOUND], [BATCH]) or the key of
 * a user-defined field. Everything else is literal text. The scheme is data, never logic:
 * users edit the template and every option code in Settings.
 */
class CodeTemplate private constructor(val source: String, val segments: List<Segment>) {

    sealed interface Segment {
        data class Literal(val text: String) : Segment
        data class Token(val key: String) : Segment
    }

    val tokenKeys: List<String> get() = segments.filterIsInstance<Segment.Token>().map { it.key }

    companion object {
        const val COMPOUND = "compound"
        const val BATCH = "batch"
        val RESERVED = setOf(COMPOUND, BATCH)
        const val DEFAULT = "{compound}-{direction}{rpm}-{position}{time}{mode}"

        private val TOKEN = Regex("""\{([A-Za-z0-9_]+)\}""")

        fun parse(source: String): CodeTemplate {
            val segments = mutableListOf<Segment>()
            var last = 0
            for (m in TOKEN.findAll(source)) {
                if (m.range.first > last) segments += Segment.Literal(source.substring(last, m.range.first))
                segments += Segment.Token(m.groupValues[1].lowercase())
                last = m.range.last + 1
            }
            if (last < source.length) segments += Segment.Literal(source.substring(last))
            return CodeTemplate(source, segments)
        }
    }
}

/** Everything the generator needs to render one code. */
data class CodeContext(
    val compoundCode: String?,
    val batch: String?,
    val fields: List<FieldDefinition>,
    val values: List<FieldValue>,
)

data class CodeResult(
    val code: String,
    /** Template tokens that had no value (normal when a parameter is not relevant). */
    val missing: List<String>,
    /** Problems the user should see, e.g. a selected option with no short code. */
    val warnings: List<String>,
)

object CodeGenerator {

    private val SEPARATORS = setOf('-', '_', '.', ' ', '/')

    fun generate(template: CodeTemplate, ctx: CodeContext): CodeResult {
        val fieldsByKey = ctx.fields.associateBy { it.key.lowercase() }
        val valuesByField = ctx.values.associateBy { it.fieldId }
        val missing = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val sb = StringBuilder()

        for (segment in template.segments) {
            when (segment) {
                is CodeTemplate.Segment.Literal -> sb.append(segment.text)
                is CodeTemplate.Segment.Token -> {
                    val rendered = when (segment.key) {
                        CodeTemplate.COMPOUND -> ctx.compoundCode?.trim().orEmpty()
                        CodeTemplate.BATCH -> ctx.batch?.trim().orEmpty()
                        else -> {
                            val field = fieldsByKey[segment.key]
                            if (field == null) {
                                warnings += "Unknown template token {${segment.key}}"
                                ""
                            } else {
                                renderField(field, valuesByField[field.id], warnings)
                            }
                        }
                    }
                    if (rendered.isEmpty()) missing += segment.key
                    sb.append(rendered)
                }
            }
        }
        return CodeResult(cleanSeparators(sb.toString()), missing, warnings)
    }

    fun generate(template: String, ctx: CodeContext): CodeResult =
        generate(CodeTemplate.parse(template), ctx)

    private fun renderField(field: FieldDefinition, value: FieldValue?, warnings: MutableList<String>): String {
        if (value == null || value.isEmpty) return ""
        return when (field.dataType) {
            FieldDataType.SINGLE_SELECT, FieldDataType.MULTI_SELECT -> {
                val selected = value.optionIds.mapNotNull { field.option(it) }.sortedBy { it.sortOrder }
                selected.joinToString("") { opt ->
                    val code = opt.code?.trim()
                    if (code.isNullOrEmpty()) {
                        warnings += "${field.displayName} \"${opt.label}\" has no short code yet"
                        ""
                    } else code
                }
            }
            FieldDataType.NUMBER -> formatNumber(value.raw)
            FieldDataType.TEXT -> value.raw?.trim().orEmpty()
            FieldDataType.BOOLEAN -> if (value.raw.toBoolean()) field.shortCode?.trim().orEmpty() else ""
        }
    }

    private fun formatNumber(raw: String?): String {
        val d = raw?.trim()?.toDoubleOrNull() ?: return raw?.trim().orEmpty()
        return if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
    }

    /** Collapse separators left behind by empty tokens: `ADA--NV1-` → `ADA-NV1`. */
    internal fun cleanSeparators(code: String): String {
        val out = StringBuilder()
        for (c in code) {
            if (c in SEPARATORS && (out.isEmpty() || out.last() in SEPARATORS)) continue
            out.append(c)
        }
        while (out.isNotEmpty() && out.last() in SEPARATORS) out.setLength(out.length - 1)
        return out.toString()
    }
}
