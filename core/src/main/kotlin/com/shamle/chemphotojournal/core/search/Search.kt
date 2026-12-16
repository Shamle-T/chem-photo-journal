package com.shamle.chemphotojournal.core.search

import java.time.LocalDate
import java.util.Locale

/** A flattened, searchable view of one photo. Built by the app from the database. */
data class SearchDocument(
    val photoId: Long,
    val compoundId: Long?,
    val capturedDate: LocalDate,
    /** Selected option ids across all fields, for structured filters. */
    val optionIds: Set<Long>,
    /** Free text: compound name/code, code, batch, option labels and codes, values, notes, filename. */
    val text: List<String>,
    val batch: String? = null,
    val favorite: Boolean = false,
)

data class SearchFilters(
    val compoundIds: Set<Long> = emptySet(),
    /** Every listed option must be present (AND across fields, which is what users expect from chips). */
    val requiredOptionIds: Set<Long> = emptySet(),
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    /** Case-insensitive "contains" match on the batch number; blank means no batch filter. */
    val batch: String? = null,
    val favoritesOnly: Boolean = false,
) {
    val isEmpty: Boolean
        get() = compoundIds.isEmpty() && requiredOptionIds.isEmpty() && from == null && to == null &&
            batch.isNullOrBlank() && !favoritesOnly
}

object SearchQuery {
    private val TERM = Regex("\"([^\"]+)\"|(\\S+)")

    /** Splits user input into lowercase terms; "quoted phrases" stay together. */
    fun terms(query: String): List<String> =
        TERM.findAll(query.trim()).map { (it.groupValues[1].ifEmpty { it.groupValues[2] }).lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }.toList()
}

object SearchEngine {

    /**
     * Every term must match somewhere in the document (AND). Results are ranked by how many
     * terms match whole words, then newest first.
     */
    fun search(docs: List<SearchDocument>, query: String, filters: SearchFilters = SearchFilters()): List<SearchDocument> {
        val terms = SearchQuery.terms(query)
        return docs.asSequence()
            .filter { passes(it, filters) }
            .mapNotNull { doc ->
                val hay = doc.text.joinToString("\n").lowercase(Locale.ROOT) + "\n" + doc.capturedDate
                if (terms.all { hay.contains(it) }) doc to terms.count { wholeWord(hay, it) } else null
            }
            .sortedWith(compareByDescending<Pair<SearchDocument, Int>> { it.second }.thenByDescending { it.first.capturedDate }.thenByDescending { it.first.photoId })
            .map { it.first }
            .toList()
    }

    private fun passes(doc: SearchDocument, f: SearchFilters): Boolean {
        if (f.compoundIds.isNotEmpty() && doc.compoundId !in f.compoundIds) return false
        if (!doc.optionIds.containsAll(f.requiredOptionIds)) return false
        if (f.from != null && doc.capturedDate.isBefore(f.from)) return false
        if (f.to != null && doc.capturedDate.isAfter(f.to)) return false
        if (f.favoritesOnly && !doc.favorite) return false
        val wanted = f.batch?.trim().orEmpty()
        if (wanted.isNotEmpty() && doc.batch?.contains(wanted, ignoreCase = true) != true) return false
        return true
    }

    private fun wholeWord(hay: String, term: String): Boolean =
        Regex("(^|[^a-z0-9])" + Regex.escape(term) + "($|[^a-z0-9])").containsMatchIn(hay)
}
