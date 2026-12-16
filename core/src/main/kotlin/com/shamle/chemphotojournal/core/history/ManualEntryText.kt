package com.shamle.chemphotojournal.core.history

/**
 * Manual daily-log entries have an optional title and a text. They are stored as `summary` (never
 * blank) and `body`. Without a title the summary is the first line of the text, so the entry still
 * has a headline; with a title the summary is the title. [split] reverses [build] exactly.
 */
object ManualEntryText {
    const val MAX_HEADLINE = 120

    data class Stored(val summary: String, val body: String?)
    data class Parts(val title: String, val text: String)

    private fun firstLine(text: String): String = text.lineSequence().first().trim().take(MAX_HEADLINE)

    fun build(title: String, text: String): Stored {
        val t = title.trim()
        val x = text.trim()
        return when {
            t.isNotEmpty() -> Stored(t, x.ifEmpty { null })
            x.isNotEmpty() -> Stored(firstLine(x), x)
            else -> Stored("Note", null)
        }
    }

    fun split(summary: String, body: String?): Parts {
        if (body == null) return Parts(summary, "")
        return if (summary == firstLine(body)) Parts("", body) else Parts(summary, body)
    }

    fun isValid(title: String, text: String): Boolean = title.isNotBlank() || text.isNotBlank()
}
