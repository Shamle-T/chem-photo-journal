package com.shamle.chemphotojournal.data.repo

import com.shamle.chemphotojournal.core.model.describe
import com.shamle.chemphotojournal.core.search.SearchDocument
import com.shamle.chemphotojournal.core.search.SearchEngine
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.PhotoEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class SearchHit(val photo: PhotoEntity, val compoundLabel: String?)

/** The built, immutable search index. Rebuilt only when photos, values, fields or compounds change. */
class SearchIndex(val docs: List<SearchDocument>, val hits: Map<Long, SearchHit>)

/**
 * Builds an in-memory index of every photo's text and structured values ([observeIndex]) and
 * filters it with the tested core [SearchEngine] ([query]). The index is a separate flow so that
 * typing or changing filters only re-runs [query] and never rebuilds the index. In-memory stays
 * (instead of Room FTS) because a year of photos is low thousands of rows; see ARCHITECTURE.md.
 */
@Singleton
class SearchRepository @Inject constructor(
    private val db: AppDatabase,
    private val fields: FieldRepository,
) {
    fun observeIndex(projectId: Long): Flow<SearchIndex> = combine(
        db.photos().observeAll(projectId),
        db.photos().observeAllValues(projectId),
        fields.observeFields(projectId),
        db.compounds().observeActive(projectId),
    ) { photos, values, fieldList, compounds ->
        val fieldsById = fieldList.associateBy { it.id }
        val compoundsById = compounds.associateBy { it.id }
        val valuesByPhoto = photoRowsToValuesByPhoto(values)
        val zone = ZoneId.systemDefault()
        val docs = ArrayList<SearchDocument>(photos.size)
        val hits = HashMap<Long, SearchHit>(photos.size * 2)
        for (p in photos) {
            val vals = valuesByPhoto[p.id].orEmpty()
            val c = p.compoundId?.let { compoundsById[it] }
            val text = buildList {
                c?.let { add(it.displayName); add(it.code); it.notes?.let(::add) }
                add(p.generatedCode); p.codeOverride?.let(::add); p.batchNumber?.let { add(it); add("batch $it") }
                add(p.localDisplayName); p.note?.let(::add)
                for (v in vals) {
                    val f = fieldsById[v.fieldId] ?: continue
                    add(v.describe(f))
                    f.unit?.let { u -> v.optionIds.mapNotNull { f.option(it) }.forEach { add("${it.label} $u") } }
                    v.optionIds.mapNotNull { f.option(it)?.code }.forEach(::add)
                }
            }
            docs += SearchDocument(
                photoId = p.id, compoundId = p.compoundId,
                capturedDate = Instant.ofEpochMilli(p.capturedAt).atZone(zone).toLocalDate(),
                optionIds = vals.flatMap { it.optionIds }.toSet(), text = text.filter { it.isNotBlank() },
                batch = p.batchNumber, favorite = p.favorite,
            )
            hits[p.id] = SearchHit(p, c?.let { it.code.ifBlank { it.displayName } })
        }
        SearchIndex(docs, hits)
    }

    /** Runs the text query and structured filters against a built index. Pure and cheap. */
    fun query(index: SearchIndex, query: String, filters: SearchFilters): List<SearchHit> =
        SearchEngine.search(index.docs, query, filters).mapNotNull { index.hits[it.photoId] }

    fun search(projectId: Long, query: Flow<String>, filters: Flow<SearchFilters>): Flow<List<SearchHit>> =
        combine(observeIndex(projectId), query, filters) { idx, q, f -> this.query(idx, q, f) }

    private fun photoRowsToValuesByPhoto(rows: List<com.shamle.chemphotojournal.data.db.PhotoFieldValueEntity>) =
        rows.groupBy { it.photoId }.mapValues { (_, r) -> photoRowsToValues(r) }
}
