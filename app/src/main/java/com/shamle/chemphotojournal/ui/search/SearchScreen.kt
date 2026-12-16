package com.shamle.chemphotojournal.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.compare.CompareLayout
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.SearchHit
import com.shamle.chemphotojournal.data.repo.SearchRepository
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.ui.components.ShareHelper
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject

enum class DateRange(val label: String, val days: Long?) { ALL("Any time", null), TODAY("Today", 0), WEEK("7 days", 6), MONTH("30 days", 29) }

data class SearchUi(
    val query: String = "",
    val compoundId: Long? = null,
    val range: DateRange = DateRange.ALL,
    /** A custom date range wins over the quick [range] chips. */
    val customFrom: LocalDate? = null,
    val customTo: LocalDate? = null,
    val optionIds: Set<Long> = emptySet(),
    val batch: String = "",
    val favoritesOnly: Boolean = false,
) {
    val hasCustomRange: Boolean get() = customFrom != null
    /** Everything except the text query and the compound/date quick chips. */
    val advancedCount: Int get() = optionIds.size + (if (batch.isNotBlank()) 1 else 0) + (if (hasCustomRange) 1 else 0)
    val activeCount: Int
        get() = advancedCount + (if (compoundId != null) 1 else 0) + (if (range != DateRange.ALL && !hasCustomRange) 1 else 0) + (if (favoritesOnly) 1 else 0)

    fun toFilters(today: LocalDate = LocalDate.now()) = SearchFilters(
        compoundIds = setOfNotNull(compoundId),
        requiredOptionIds = optionIds,
        from = customFrom ?: range.days?.let { today.minusDays(it) },
        to = customTo,
        batch = batch.trim().ifBlank { null },
        favoritesOnly = favoritesOnly,
    )
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    projects: ProjectRepository,
    compounds: CompoundRepository,
    fields: FieldRepository,
    private val search: SearchRepository,
) : ViewModel() {
    val ui = MutableStateFlow(SearchUi())
    val selected = MutableStateFlow<List<Long>>(emptyList())
    private val projectId = projects.currentProjectId.filterNotNull()

    val compoundList = projectId.flatMapLatest { compounds.observeActive(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Select fields that can be used as option filters (single/multi select, active, with options). */
    val filterFields = projectId.flatMapLatest { fields.observeFields(it) }
        .map { list -> list.filter { f -> f.active && f.dataType.isSelect && f.options.any { it.active } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // The index is built once per data change and shared; typing or toggling filters only re-runs the cheap query.
    private val index = projectId.flatMapLatest { search.observeIndex(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val results = combine(index.filterNotNull(), ui.debounce(150)) { idx, u -> search.query(idx, u.query, u.toFilters()) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setQuery(q: String) = ui.update { it.copy(query = q) }
    fun setCompound(id: Long?) = ui.update { it.copy(compoundId = id) }
    fun setRange(r: DateRange) = ui.update { it.copy(range = r, customFrom = null, customTo = null) }
    fun setCustomRange(from: LocalDate?, to: LocalDate?) = ui.update { it.copy(customFrom = from, customTo = to ?: from, range = DateRange.ALL) }
    fun setBatch(b: String) = ui.update { it.copy(batch = b) }
    fun setFavoritesOnly(on: Boolean) = ui.update { it.copy(favoritesOnly = on) }
    fun clearFilters() = ui.update { SearchUi(query = it.query) }

    /** Single-select fields allow one option; multi-select fields AND their options together. */
    fun toggleOption(field: FieldDefinition, optionId: Long) = ui.update { u ->
        val fieldOptionIds = field.options.map { it.id }.toSet()
        val next = when {
            optionId in u.optionIds -> u.optionIds - optionId
            field.dataType == FieldDataType.SINGLE_SELECT -> u.optionIds - fieldOptionIds + optionId
            else -> u.optionIds + optionId
        }
        u.copy(optionIds = next)
    }

    fun removeOption(optionId: Long) = ui.update { it.copy(optionIds = it.optionIds - optionId) }

    fun toggleSelected(id: Long) = selected.update { if (id in it) it - id else it + id }
    fun selectAll(ids: List<Long>) { selected.value = ids }
    fun clearSelection() { selected.value = emptyList() }
}

private val rangeFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    contentPadding: PaddingValues,
    onOpenPhoto: (Long) -> Unit,
    onCompare: (List<Long>) -> Unit,
    onUpload: (List<Long>) -> Unit,
    vm: SearchViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val compounds by vm.compoundList.collectAsStateWithLifecycle()
    val fieldList by vm.filterFields.collectAsStateWithLifecycle()
    val selectedRaw by vm.selected.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSheet by remember { mutableStateOf(false) }

    val hits = results
    val hitIds = remember(hits) { hits?.map { it.photo.id }.orEmpty() }
    // Keep the selection in the order it was made, dropping photos that no longer match.
    val selected = remember(selectedRaw, hitIds) { val ok = hitIds.toSet(); selectedRaw.filter { it in ok } }
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { vm.clearSelection() }

    Column(Modifier.fillMaxSize().padding(contentPadding).statusBarsPadding()) {
        if (selecting) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vm::clearSelection) { Icon(Icons.Outlined.Close, "Cancel selection") }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text("${selected.size} selected", style = MaterialTheme.typography.titleLarge)
                    if (selected.size !in CompareLayout.MIN_PHOTOS..CompareLayout.MAX_PHOTOS) {
                        Text("Pick 2–4 photos to compare", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { vm.selectAll(hitIds) }, enabled = selected.size < hitIds.size) { Icon(Icons.Outlined.SelectAll, "Select all") }
            }
        } else {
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
                item {
                    FilterChip(
                        selected = ui.favoritesOnly, onClick = { vm.setFavoritesOnly(!ui.favoritesOnly) }, label = { Text("Best photos") },
                        leadingIcon = { Icon(if (ui.favoritesOnly) Icons.Filled.Star else Icons.Outlined.StarOutline, null, Modifier.size(18.dp)) },
                    )
                }
                item {
                    FilterChip(
                        selected = ui.advancedCount > 0, onClick = { showSheet = true },
                        label = { Text(if (ui.advancedCount > 0) "Filters · ${ui.advancedCount}" else "Filters") },
                        leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp)) },
                    )
                }
                items(DateRange.entries) { r ->
                    FilterChip(selected = ui.range == r && !ui.hasCustomRange, onClick = { vm.setRange(r) }, label = { Text(r.label) })
                }
            }
            if (compounds.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(compounds, key = { it.id }) { c ->
                    val on = ui.compoundId == c.id
                    FilterChip(selected = on, onClick = { vm.setCompound(if (on) null else c.id) }, label = { Text(c.code.ifBlank { c.displayName }) })
                }
            }
            ActiveFilters(ui, fieldList, compounds.associate { it.id to it.code.ifBlank { it.displayName } }, vm)
        }

        when {
            hits == null -> Unit
            hits.isEmpty() -> EmptyState(Icons.Outlined.ImageSearch, "Nothing found", "Try a compound code, a parameter like \"confined\", a status, a date (2026-10-07) or words from a note.",
                action = if (ui.activeCount > 0) { { OutlinedButton(onClick = vm::clearFilters) { Text("Clear filters") } } } else null)
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(116.dp), modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        if (selecting) "Tap photos to add or remove them" else "${hits.size} photo${if (hits.size == 1) "" else "s"} · long-press to select",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(hits, key = { it.photo.id }) { hit ->
                    ResultTile(hit, selected = hit.photo.id in selected, selecting = selecting, onClick = {
                        if (selecting) vm.toggleSelected(hit.photo.id) else onOpenPhoto(hit.photo.id)
                    }, onLongClick = { vm.toggleSelected(hit.photo.id) })
                }
            }
        }

        if (selecting) SelectionActions(
            canCompare = selected.size in CompareLayout.MIN_PHOTOS..CompareLayout.MAX_PHOTOS,
            onCompare = { onCompare(selected); vm.clearSelection() },
            onShare = {
                val byId = hits.orEmpty().associateBy { it.photo.id }
                ShareHelper.sharePhotos(context, selected.mapNotNull { byId[it]?.photo?.mediaStoreUri })
            },
            onUpload = { onUpload(selected) },
        )
    }

    if (showSheet) FilterSheet(ui, fieldList, hits?.size, vm) { showSheet = false }
}

@Composable
private fun SelectionActions(canCompare: Boolean, onCompare: () -> Unit, onShare: () -> Unit, onUpload: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onCompare, enabled = canCompare, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Compare, null, Modifier.size(18.dp)); Text("Compare", Modifier.padding(start = 6.dp))
            }
            FilledTonalButton(onClick = onShare, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Text("Share", Modifier.padding(start = 6.dp))
            }
            FilledTonalButton(onClick = onUpload, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.CloudUpload, null, Modifier.size(18.dp)); Text("Upload", Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** Removable chips for every active filter, plus "Clear all". */
@Composable
private fun ActiveFilters(ui: SearchUi, fields: List<FieldDefinition>, compoundLabels: Map<Long, String>, vm: SearchViewModel) {
    val optionLabels = remember(fields) { fields.flatMap { f -> f.options.map { it.id to it.label } }.toMap() }
    val chips = buildList<Pair<String, () -> Unit>> {
        ui.compoundId?.let { id -> add((compoundLabels[id] ?: "Compound") to { vm.setCompound(null) }) }
        if (ui.hasCustomRange) {
            val a = ui.customFrom!!.format(rangeFormat)
            val b = ui.customTo?.format(rangeFormat)
            add((if (b == null || b == a) a else "$a – $b") to { vm.setRange(DateRange.ALL) })
        } else if (ui.range != DateRange.ALL) add(ui.range.label to { vm.setRange(DateRange.ALL) })
        if (ui.favoritesOnly) add("Best photos" to { vm.setFavoritesOnly(false) })
        if (ui.batch.isNotBlank()) add("Batch: ${ui.batch.trim()}" to { vm.setBatch("") })
        ui.optionIds.forEach { id -> add((optionLabels[id] ?: "Option") to { vm.removeOption(id) }) }
    }
    if (chips.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        items(chips) { (label, remove) ->
            InputChip(
                selected = true, onClick = remove, label = { Text(label) },
                trailingIcon = { Icon(Icons.Outlined.Close, "Remove filter", Modifier.size(18.dp)) },
            )
        }
        item { TextButton(onClick = vm::clearFilters) { Text("Clear all") } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(ui: SearchUi, fields: List<FieldDefinition>, resultCount: Int?, vm: SearchViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showPicker by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::clearFilters, enabled = ui.activeCount > 0) { Text("Clear all") }
            }

            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Best photos only", style = MaterialTheme.typography.bodyLarge)
                    Text("Photos you starred", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = ui.favoritesOnly, onCheckedChange = vm::setFavoritesOnly)
            }

            SectionHeader("Batch")
            OutlinedTextField(
                value = ui.batch, onValueChange = vm::setBatch, singleLine = true, placeholder = { Text("e.g. B1") },
                trailingIcon = if (ui.batch.isNotEmpty()) { { IconButton(onClick = { vm.setBatch("") }) { Icon(Icons.Outlined.Close, "Clear batch") } } } else null,
                modifier = Modifier.fillMaxWidth(),
            )

            SectionHeader("Date range")
            OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                val from = ui.customFrom
                Text(
                    if (from == null) "Choose custom dates" else {
                        val to = ui.customTo
                        if (to == null || to == from) from.format(rangeFormat) else "${from.format(rangeFormat)} – ${to.format(rangeFormat)}"
                    },
                    Modifier.padding(start = 8.dp),
                )
            }

            fields.forEach { f ->
                SectionHeader(f.displayName)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    f.options.filter { it.active }.forEach { o ->
                        FilterChip(
                            selected = o.id in ui.optionIds, onClick = { vm.toggleOption(f, o.id) },
                            label = { Text(if (!f.unit.isNullOrBlank() && o.label.all { it.isDigit() }) "${o.label} ${f.unit}" else o.label) },
                        )
                    }
                }
            }

            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(top = 24.dp).heightIn(min = 52.dp)) {
                Text(resultCount?.let { "Show $it photo${if (it == 1) "" else "s"}" } ?: "Show results")
            }
        }
    }
    if (showPicker) DateRangeDialog(ui.customFrom, ui.customTo, onDismiss = { showPicker = false }) { from, to ->
        showPicker = false
        vm.setCustomRange(from, to)
    }
}

private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangeDialog(from: LocalDate?, to: LocalDate?, onDismiss: () -> Unit, onConfirm: (LocalDate, LocalDate) -> Unit) {
    val state = rememberDateRangePickerState(initialSelectedStartDateMillis = from?.toUtcMillis(), initialSelectedEndDateMillis = to?.toUtcMillis())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = state.selectedStartDateMillis != null,
                onClick = {
                    val start = state.selectedStartDateMillis?.toUtcDate()
                    val end = state.selectedEndDateMillis?.toUtcDate()
                    if (start != null) onConfirm(start, end ?: start)
                },
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DateRangePicker(state = state, modifier = Modifier.weight(1f, fill = false), showModeToggle = true)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultTile(hit: SearchHit, selected: Boolean, selecting: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(
            onClick = onClick,
            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
        ),
    ) {
        val frame = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier
        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).then(frame)) {
            PhotoThumb(hit.photo.mediaStoreUri, Modifier.fillMaxSize())
            if (selected) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)))
            if (hit.photo.favorite) Icon(Icons.Filled.Star, "Best", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
            if (selecting) Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.75f))
                    .border(1.5.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp)) }
        }
        val code = hit.photo.codeOverride ?: hit.photo.generatedCode
        Text(code.ifBlank { hit.compoundLabel ?: "—" }, style = CodeTextStyle.copy(fontSize = MaterialTheme.typography.labelMedium.fontSize), maxLines = 1, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
        Text(Formats.relativeDay(hit.photo.capturedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp))
    }
}
