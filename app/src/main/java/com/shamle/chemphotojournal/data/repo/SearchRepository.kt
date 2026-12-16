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

/**
 * Milestone 1 search: builds an in-memory index of every photo's text and structured
 * values and filters it with the tested core [SearchEngine]. Fast enough for a
 * year of photos (thousands); Milestone 4 moves the text part to Room FTS.
 */
@Singleton
class SearchRepository @Inject constructor(
    private val db: AppDatabase,
    private val fields: FieldRepository,
) {
    fun search(projectId: Long, query: Flow<String>, filters: Flow<SearchFilters>): Flow<List<SearchHit>> {
        val index = combine(
            db.photos().observeAll(projectId),
            db.photos().observeAllValues(projectId),
            fields.observeFields(projectId),
            db.compounds().observeActive(projectId),
        ) { photos, values, fieldList, compounds ->
            val fieldsById = fieldList.associateBy { it.id }
            val compoundsById = compounds.associateBy { it.id }
            val valuesByPhoto = photoRowsToValuesByPhoto(values)
            val zone = ZoneId.systemDefault()
            photos.map { p ->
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
                val doc = SearchDocument(
                    photoId = p.id, compoundId = p.compoundId,
                    capturedDate = Instant.ofEpochMilli(p.capturedAt).atZone(zone).toLocalDate(),
                    optionIds = vals.flatMap { it.optionIds }.toSet(), text = text.filter { it.isNotBlank() },
                )
                Triple(doc, p, c?.let { it.code.ifBlank { it.displayName } })
            }
        }
        return combine(index, query, filters) { entries, q, f ->
            val byId = entries.associateBy { it.first.photoId }
            SearchEngine.search(entries.map { it.first }, q, f).mapNotNull { d -> byId[d.photoId]?.let { SearchHit(it.second, it.third) } }
        }
    }

    private fun photoRowsToValuesByPhoto(rows: List<com.shamle.chemphotojournal.data.db.PhotoFieldValueEntity>) =
        rows.groupBy { it.photoId }.mapValues { (_, r) -> photoRowsToValues(r) }
}
