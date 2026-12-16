package com.shamle.chemphotojournal.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.history.ManualEntryText
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.repo.DayStats
import com.shamle.chemphotojournal.data.repo.JournalEvent
import com.shamle.chemphotojournal.data.repo.JournalRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.isEdited
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.MetaPill
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class JournalUiState(
    val day: LocalDate,
    val entries: List<JournalEntryEntity> = emptyList(),
    val stats: DayStats = DayStats(),
    val loaded: Boolean = false,
) {
    val isToday: Boolean get() = day == LocalDate.now()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class JournalViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val journal: JournalRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val dayFlow = savedState.getStateFlow(KEY_DAY, LocalDate.now().toEpochDay())

    val state: StateFlow<JournalUiState> = combine(projects.currentProjectId.filterNotNull(), dayFlow) { pid, d -> pid to LocalDate.ofEpochDay(d) }
        .flatMapLatest { (pid, day) ->
            combine(journal.observeDay(pid, day), journal.observeDayStats(pid, day)) { e, s -> JournalUiState(day, e, s, true) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JournalUiState(LocalDate.now()))

    private fun setDay(d: LocalDate) { savedState[KEY_DAY] = d.toEpochDay() }
    fun previousDay() = setDay(state.value.day.minusDays(1))
    fun nextDay() { if (state.value.day < LocalDate.now()) setDay(state.value.day.plusDays(1)) }
    fun goTo(d: LocalDate) = setDay(d)
    fun today() = setDay(LocalDate.now())

    fun add(title: String, text: String, at: Long) = viewModelScope.launch {
        val pid = projects.currentProjectId.filterNotNull().first()
        journal.addManual(pid, title, text, at)
        // Jump to the entry's day so a back-dated entry is visible right away.
        setDay(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate())
    }

    fun update(id: Long, title: String, text: String, at: Long) = viewModelScope.launch { journal.updateManual(id, title, text, at) }
    fun delete(id: Long) = viewModelScope.launch { journal.softDelete(id) }
    fun undoDelete(id: Long) = viewModelScope.launch { journal.restore(id) }

    private companion object { const val KEY_DAY = "day" }
}

/** What the editor sheet starts with; [id] is null for a new entry. */
private data class EditorInit(val id: Long?, val title: String, val text: String, val at: Long)

private val dayTitle = DateTimeFormatter.ofPattern("EEEE")
private val dayDate = DateTimeFormatter.ofPattern("d MMMM yyyy")
private val chipDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(onBack: () -> Unit, onOpenHistory: (String, Long) -> Unit, vm: JournalViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<EditorInit?>(null) }
    var pickingDay by remember { mutableStateOf(false) }

    fun delete(e: JournalEntryEntity) {
        vm.delete(e.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Entry deleted", "Undo", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) vm.undoDelete(e.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Daily log") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { if (!state.isToday) TextButton(onClick = vm::today) { Text("Today") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    // New entries default to now on today, otherwise to noon of the viewed day.
                    val at = if (state.isToday) now else state.day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    editing = EditorInit(null, "", "", at)
                },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add entry") },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        ) {
            item {
                DayHeader(
                    state.day, canGoNext = state.day < LocalDate.now(),
                    onPrevious = vm::previousDay, onNext = vm::nextDay, onPick = { pickingDay = true },
                )
            }
            item { Spacer(Modifier.height(12.dp)); StatsCard(state.stats); Spacer(Modifier.height(20.dp)) }
            if (state.entries.isEmpty() && state.loaded) {
                item {
                    EmptyState(
                        Icons.Outlined.Book, "Nothing logged on this day",
                        "Sessions, new compounds and notes appear here automatically. Add your own entry with the button below; it can be back-dated.",
                    )
                }
            } else {
                items(state.entries, key = { it.id }) { e ->
                    val isLast = e.id == state.entries.last().id
                    if (e.isManual) {
                        ManualRow(
                            e, isLast,
                            onEdit = {
                                val p = ManualEntryText.split(e.summary, e.body)
                                editing = EditorInit(e.id, p.title, p.text, e.occurredAt)
                            },
                            onDelete = { delete(e) },
                            onHistory = { onOpenHistory(TargetType.JOURNAL, e.id) },
                        )
                    } else TimelineRow(e, isLast) { AutoCard(e) }
                }
            }
        }
    }

    if (pickingDay) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = state.day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDay = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        vm.goTo(if (d.isAfter(LocalDate.now())) LocalDate.now() else d)
                    }
                    pickingDay = false
                }) { Text("Go to day") }
            },
            dismissButton = { TextButton(onClick = { pickingDay = false }) { Text("Cancel") } },
        ) { DatePicker(state = picker) }
    }

    editing?.let { init ->
        EntryEditorSheet(
            init = init,
            onDismiss = { editing = null },
            onSave = { title, text, at ->
                if (init.id == null) vm.add(title, text, at) else vm.update(init.id, title, text, at)
                editing = null
            },
        )
    }
}

@Composable
private fun DayHeader(day: LocalDate, canGoNext: Boolean, onPrevious: () -> Unit, onNext: () -> Unit, onPick: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous day") }
            Surface(
                onClick = onPick, modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(Modifier.padding(vertical = 8.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Outlined.CalendarMonth, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (day == LocalDate.now()) "Today" else dayTitle.format(day), style = MaterialTheme.typography.titleMedium)
                        Text(dayDate.format(day), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            IconButton(onClick = onNext, enabled = canGoNext, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next day") }
        }
    }
}

@Composable
private fun StatsCard(stats: DayStats) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Stat(stats.photos, if (stats.photos == 1) "photo" else "photos")
            Stat(stats.sessions, if (stats.sessions == 1) "session" else "sessions")
            Stat(stats.compounds, if (stats.compounds == 1) "compound" else "compounds")
        }
    }
}

@Composable
private fun Stat(value: Int, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun iconFor(eventType: String, manual: Boolean): ImageVector = when {
    manual -> Icons.Outlined.Edit
    eventType == JournalEvent.PROJECT_CREATED -> Icons.Outlined.Folder
    eventType == JournalEvent.SESSION_STARTED -> Icons.Outlined.PlayCircle
    eventType == JournalEvent.SESSION_FINISHED -> Icons.Outlined.CheckCircle
    eventType == JournalEvent.PHOTO_CAPTURED -> Icons.Outlined.CameraAlt
    eventType == JournalEvent.COMPOUND_CREATED -> Icons.Outlined.Science
    eventType == JournalEvent.NOTE_ADDED -> Icons.Outlined.Edit
    else -> Icons.Outlined.Schedule
}

/** Time on the left, a rail with the event icon in the middle, content on the right. */
@Composable
private fun TimelineRow(e: JournalEntryEntity, isLast: Boolean, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val line = scheme.outlineVariant
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Text(
            Formats.time(e.occurredAt), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
            modifier = Modifier.width(46.dp).padding(top = 12.dp),
        )
        Box(
            Modifier.width(40.dp).fillMaxHeight().drawBehind {
                val x = size.width / 2
                drawLine(line, Offset(x, 0f), Offset(x, if (isLast) 24.dp.toPx() else size.height), strokeWidth = 2.dp.toPx())
            },
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                Modifier.padding(top = 4.dp).size(32.dp).clip(CircleShape).background(if (e.isManual) scheme.secondary else scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    iconFor(e.eventType, e.isManual), null, modifier = Modifier.size(18.dp),
                    tint = if (e.isManual) scheme.onSecondary else scheme.onPrimaryContainer,
                )
            }
        }
        Box(Modifier.weight(1f).padding(bottom = 10.dp)) { content() }
    }
}

@Composable
private fun AutoCard(e: JournalEntryEntity) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(e.summary, style = MaterialTheme.typography.titleSmall)
            e.body?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualRow(e: JournalEntryEntity, isLast: Boolean, onEdit: () -> Unit, onDelete: () -> Unit, onHistory: () -> Unit) {
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { target ->
        if (target == SwipeToDismissBoxValue.EndToStart) { onDelete(); true } else false
    })
    TimelineRow(e, isLast) {
        SwipeToDismissBox(
            state = dismiss,
            enableDismissFromStartToEnd = false,
            backgroundContent = {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(end = 20.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) { Icon(Icons.Outlined.Delete, "Delete entry", tint = MaterialTheme.colorScheme.onErrorContainer) }
            },
        ) { ManualCard(e, onEdit, onDelete, onHistory) }
    }
}

@Composable
private fun ManualCard(e: JournalEntryEntity, onEdit: () -> Unit, onDelete: () -> Unit, onHistory: () -> Unit) {
    val parts = ManualEntryText.split(e.summary, e.body)
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = onEdit, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (parts.title.isNotBlank()) Text(parts.title, style = MaterialTheme.typography.titleSmall)
                if (parts.text.isNotBlank()) Text(parts.text, style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    MetaPill("Manual")
                    if (e.isEdited) {
                        TextButton(onClick = onHistory, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(28.dp)) {
                            Icon(Icons.Outlined.History, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Edited · ${Formats.relativeDay(e.updatedAt)}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Entry options") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Outlined.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text("History") }, leadingIcon = { Icon(Icons.Outlined.History, null) }, onClick = { menu = false; onHistory() })
                    DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryEditorSheet(init: EditorInit, onDismiss: () -> Unit, onSave: (title: String, text: String, at: Long) -> Unit) {
    var title by rememberSaveable { mutableStateOf(init.title) }
    var text by rememberSaveable { mutableStateOf(init.text) }
    var at by rememberSaveable { mutableLongStateOf(init.at) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val zoned = Instant.ofEpochMilli(at).atZone(zone)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (init.id == null) "New log entry" else "Edit log entry", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = title, onValueChange = { title = it }, label = { Text("Title (optional)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text("What happened?") },
                minLines = 4, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AssistChip(onClick = { pickDate = true }, label = { Text(chipDate.format(zoned)) }, leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp)) })
                AssistChip(onClick = { pickTime = true }, label = { Text(Formats.time(at)) }, leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)) })
            }
            Text(
                "Change the date or time to record something that happened earlier.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(title, text, at) }, enabled = ManualEntryText.isValid(title, text), modifier = Modifier.height(48.dp)) { Text("Save") }
            }
        }
    }

    if (pickDate) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = zoned.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        at = ZonedDateTime.of(d, zoned.toLocalTime(), zone).toInstant().toEpochMilli()
                    }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state = picker) }
    }

    if (pickTime) {
        val picker = rememberTimePickerState(initialHour = zoned.hour, initialMinute = zoned.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text("Time") },
            text = { Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) { TimePicker(state = picker) } },
            confirmButton = {
                TextButton(onClick = {
                    at = ZonedDateTime.of(zoned.toLocalDate(), LocalTime.of(picker.hour, picker.minute), zone).toInstant().toEpochMilli()
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
        )
    }
}
