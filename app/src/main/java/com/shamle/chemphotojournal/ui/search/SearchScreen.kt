package com.shamle.chemphotojournal.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.SearchHit
import com.shamle.chemphotojournal.data.repo.SearchRepository
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import javax.inject.Inject

enum class DateRange(val label: String, val days: Long?) { ALL("Any time", null), TODAY("Today", 0), WEEK("7 days", 6), MONTH("30 days", 29) }

data class SearchUi(val query: String = "", val compoundId: Long? = null, val range: DateRange = DateRange.ALL)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    projects: ProjectRepository,
    compounds: CompoundRepository,
    search: SearchRepository,
) : ViewModel() {
    val ui = MutableStateFlow(SearchUi())
    private val projectId = projects.currentProjectId.filterNotNull()

    val compoundList = projectId.flatMapLatest { compounds.observeActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val results = projectId.flatMapLatest { pid ->
        val debounced = ui.debounce(150)
        search.search(
            pid,
            debounced.map { it.query }.distinctUntilChanged(),
            debounced.map { u ->
                SearchFilters(compoundIds = setOfNotNull(u.compoundId), from = u.range.days?.let { LocalDate.now().minusDays(it) })
            }.distinctUntilChanged(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(q: String) = ui.update { it.copy(query = q) }
    fun setCompound(id: Long?) = ui.update { it.copy(compoundId = id) }
    fun setRange(r: DateRange) = ui.update { it.copy(range = r) }
}

@Composable
fun SearchScreen(contentPadding: PaddingValues, onOpenPhoto: (Long) -> Unit, vm: SearchViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val compounds by vm.compoundList.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().padding(contentPadding).statusBarsPadding()) {
        Text("Search", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 12.dp))
        OutlinedTextField(
            value = ui.query, onValueChange = vm::setQuery, singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = if (ui.query.isNotEmpty()) { { IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Outlined.Close, "Clear") } } } else null,
            placeholder = { Text("BMO, 7000 RPM, confined, failed, a note…") },
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DateRange.entries) { r -> FilterChip(selected = ui.range == r, onClick = { vm.setRange(r) }, label = { Text(r.label) }) }
        }
        if (compounds.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(compounds, key = { it.id }) { c ->
                val selected = ui.compoundId == c.id
                FilterChip(selected = selected, onClick = { vm.setCompound(if (selected) null else c.id) }, label = { Text(c.code.ifBlank { c.displayName }) })
            }
        }
        val hits = results
        when {
            hits == null -> Unit
            hits.isEmpty() -> EmptyState(Icons.Outlined.ImageSearch, "Nothing found", "Try a compound code, a parameter like \"confined\", a status, a date (2026-10-07) or words from a note.")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(116.dp),
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("${hits.size} photo${if (hits.size == 1) "" else "s"}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(hits, key = { it.photo.id }) { hit -> ResultTile(hit) { onOpenPhoto(hit.photo.id) } }
            }
        }
    }
}

@Composable
private fun ResultTile(hit: SearchHit, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
            PhotoThumb(hit.photo.mediaStoreUri, Modifier.fillMaxSize())
            if (hit.photo.favorite) Icon(Icons.Filled.Star, "Best", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
        }
        val code = hit.photo.codeOverride ?: hit.photo.generatedCode
        Text(code.ifBlank { hit.compoundLabel ?: "—" }, style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize), maxLines = 1, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
        Text(Formats.relativeDay(hit.photo.capturedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp))
    }
}

