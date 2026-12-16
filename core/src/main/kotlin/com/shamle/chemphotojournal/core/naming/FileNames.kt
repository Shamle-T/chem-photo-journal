package com.shamle.chemphotojournal.core.naming

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object FileNames {
    private const val MAX_LENGTH = 120
    private val ILLEGAL = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
    private val WHITESPACE = Regex("""\s+""")
    private val REPEATED_UNDERSCORE = Regex("_{2,}")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

    /**
     * Makes a name safe for MediaStore, Gallery and Google Drive. Keeps the extension, if any.
     */
    fun sanitize(name: String, fallback: String = "photo"): String {
        val trimmed = name.trim()
        val dot = trimmed.lastIndexOf('.')
        val (base, ext) = if (dot > 0 && dot >= trimmed.length - 6 && dot < trimmed.length - 1) {
            trimmed.substring(0, dot) to trimmed.substring(dot + 1)
        } else trimmed to ""
        val cleanExt = ext.replace(ILLEGAL, "").replace(WHITESPACE, "").lowercase()
        var cleanBase = base.replace(ILLEGAL, "_").replace(WHITESPACE, "_")
            .replace(REPEATED_UNDERSCORE, "_").trim('.', '_', ' ')
        if (cleanBase.isEmpty()) cleanBase = fallback
        val room = MAX_LENGTH - (if (cleanExt.isEmpty()) 0 else cleanExt.length + 1)
        if (cleanBase.length > room) cleanBase = cleanBase.take(room).trimEnd('.', '_')
        return if (cleanExt.isEmpty()) cleanBase else "$cleanBase.$cleanExt"
    }

    /** `ADASDA-CW7-NV1_2026-10-07_143205_01.jpg`, or `CPJ_2026-10-07_143205_01.jpg` without a code. */
    fun photoFileName(code: String?, capturedAt: LocalDateTime, sequence: Int, extension: String = "jpg"): String {
        val prefix = code?.takeIf { it.isNotBlank() } ?: "CPJ"
        val seq = sequence.coerceAtLeast(1).toString().padStart(2, '0')
        return sanitize("${prefix}_${STAMP.format(capturedAt)}_$seq.$extension")
    }
}
