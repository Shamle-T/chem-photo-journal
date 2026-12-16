package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.search.SearchDocument
import com.shamle.chemphotojournal.core.search.SearchEngine
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.core.search.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class SearchTest {
    private val docs = listOf(
        SearchDocument(1, 10, LocalDate.of(2026, 10, 7), setOf(1, 5), listOf("BMO", "BMO-CW7-NV1", "Clockwise", "7000 RPM", "Confined", "Failed", "BMO-CW7_2026-10-07.jpg")),
        SearchDocument(2, 11, LocalDate.of(2026, 10, 8), setOf(2, 5), listOf("ADA", "ADA-AW7-SC2", "Anticlockwise", "7000 RPM", "Continuous", "Recrystallized", "Transferred to fresh solvent")),
        SearchDocument(3, 11, LocalDate.of(2026, 11, 1), setOf(2), listOf("ADA", "ADA-AW", "Successful")),
    )
    private fun ids(q: String, f: SearchFilters = SearchFilters()) = SearchEngine.search(docs, q, f).map { it.photoId }

    @Test fun `compound code`() = assertEquals(listOf(1L), ids("BMO"))
    @Test fun `rpm phrase matches both terms`() = assertEquals(listOf(2L, 1L), ids("7000 RPM"))
    @Test fun `parameter label case insensitive`() = assertEquals(listOf(1L), ids("confined"))
    @Test fun `status`() = assertEquals(listOf(1L), ids("failed"))
    @Test fun `process state`() = assertEquals(listOf(2L), ids("recrystallized"))
    @Test fun `date`() = assertEquals(listOf(2L), ids("2026-10-08"))
    @Test fun `quoted note phrase`() = assertEquals(listOf(2L), ids("\"fresh solvent\""))
    @Test fun `empty query returns everything newest first`() = assertEquals(listOf(3L, 2L, 1L), ids(""))
    @Test fun `compound filter`() = assertEquals(listOf(3L, 2L), ids("", SearchFilters(compoundIds = setOf(11))))
    @Test fun `option filters are AND`() = assertEquals(listOf(2L), ids("", SearchFilters(requiredOptionIds = setOf(2, 5))))
    @Test fun `date range`() = assertEquals(listOf(2L, 1L), ids("", SearchFilters(from = LocalDate.of(2026, 10, 1), to = LocalDate.of(2026, 10, 31))))
    @Test fun `whole word matches rank higher`() = assertEquals(listOf(3L, 2L), ids("ada"))
    @Test fun `terms parsing`() = assertEquals(listOf("fresh solvent", "bmo"), SearchQuery.terms("\"Fresh Solvent\"  BMO"))
}
