package com.shamle.chemphotojournal.core.history

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One changed field: [before]/[after] are null when the value was absent or JSON null. */
data class FieldChange(val path: String, val before: String?, val after: String?) {
    /** "photo.codeOverride" → "Code override"; "values[0].raw" → "Values 1 · Raw". */
    val label: String get() = JsonDiff.humanize(path)
}

/** Pure helpers that turn audit-event JSON snapshots into a human-readable list of changes. */
object JsonDiff {
    /** Path used when one side is not a JSON object (e.g. the plain text "favorite=true"). */
    const val RAW = "value"

    private val parser = Json { isLenient = false }

    /** Flattens a JSON object to dotted paths ("a.b", "list[0].x"); null when [text] is not a JSON object. */
    fun flatten(text: String?): Map<String, String?>? {
        if (text.isNullOrBlank()) return null
        val element = try { parser.parseToJsonElement(text) } catch (e: Exception) { return null }
        if (element !is JsonObject) return null
        val out = linkedMapOf<String, String?>()
        walk("", element, out)
        return out
    }

    private fun walk(path: String, e: JsonElement, out: MutableMap<String, String?>) {
        when (e) {
            is JsonObject -> if (e.isEmpty()) { if (path.isNotEmpty()) out[path] = "{}" }
            else e.forEach { (k, v) -> walk(if (path.isEmpty()) k else "$path.$k", v, out) }
            is JsonArray -> if (e.isEmpty()) { out[path] = "[]" }
            else e.forEachIndexed { i, v -> walk("$path[$i]", v, out) }
            is JsonNull -> out[path] = null
            is JsonPrimitive -> out[path] = e.content
        }
    }

    /**
     * Lists the fields that differ between two snapshots, in the order they appear (removed/changed
     * keys of [before] first, then keys that only exist in [after]). Keys whose last path segment is in
     * [ignore] (e.g. "updatedAt") are skipped. If either side is not a JSON object the whole text is
     * compared as a single [RAW] change.
     */
    fun diff(before: String?, after: String?, ignore: Set<String> = emptySet()): List<FieldChange> {
        val b = flatten(before)
        val a = flatten(after)
        if ((b == null && !before.isNullOrBlank()) || (a == null && !after.isNullOrBlank())) {
            val bt = before?.takeIf { it.isNotBlank() }
            val at = after?.takeIf { it.isNotBlank() }
            return if (bt == at) emptyList() else listOf(FieldChange(RAW, bt, at))
        }
        val bm = b ?: emptyMap()
        val am = a ?: emptyMap()
        val keys = LinkedHashSet<String>().apply { addAll(bm.keys); addAll(am.keys) }
        return keys.filter { lastSegment(it) !in ignore }.mapNotNull { k ->
            val bv = bm[k]
            val av = am[k]
            if (bm.containsKey(k) == am.containsKey(k) && bv == av) null else FieldChange(k, bv, av)
        }
    }

    private fun lastSegment(path: String): String = path.substringAfterLast('.').substringBefore('[')

    /** Turns a JSON path into a readable label. */
    fun humanize(path: String): String {
        if (path == RAW) return "Value"
        return path.split('.').joinToString(" · ") { seg ->
            val name = seg.substringBefore('[')
            val idx = Regex("\\[(\\d+)]").findAll(seg).joinToString("") { " ${it.groupValues[1].toInt() + 1}" }
            val words = name.replace(Regex("([a-z0-9])([A-Z])"), "$1 $2").lowercase()
            (words.replaceFirstChar { it.uppercase() } + idx).trim()
        }
    }
}
