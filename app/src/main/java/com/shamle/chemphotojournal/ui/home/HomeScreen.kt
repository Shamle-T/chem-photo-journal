package com.shamle.chemphotojournal.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.data.db.CompoundWithStats
import com.shamle.chemphotojournal.data.db.JournalEntryEntity
import com.shamle.chemphotojournal.data.db.ProjectEntity
import com.shamle.chemphotojournal.data.db.SessionSummary
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.JournalRepository
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.PhotoThumb
import com.shamle.chemphotojournal.ui.components.SectionHeader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

data class HomeState(
    val project: ProjectEntity? = null,
    val openSession: SessionSummary? = null,
    val recentSessions: List<SessionSummary> = emptyList(),
    val compounds: List<CompoundWithStats> = emptyList(),
    val photosToday: Int = 0,
    val sessionsToday: Int = 0,
    val journalToday: List<JournalEntryEntity> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    projects: ProjectRepository,
    sessions: SessionRepository,
    compounds: CompoundRepository,
    photos: PhotoRepository,
    journal: JournalRepository,
) : ViewModel() {
    val state = projects.currentProjectId.filterNotNull().flatMapLatest { pid ->
        val today = Formats.startOfToday()
        combine(
            projects.currentProject,
            sessions.observeSummaries(pid, 12),
            compounds.observeWithStats(pid),
            photos.observeSince(pid, today),
            journal.observeDay(pid, LocalDate.now()),
        ) { project, summaries, compoundList, todayPhotos, todayLog ->
            HomeState(
                project = project,
                openSession = summaries.firstOrNull { it.session.endedAt == null },
                recentSessions = summaries.filter { it.session.endedAt != null }.take(6),
                compounds = compoundList.take(10),
                photosToday = todayPhotos.size,
                sessionsToday = summaries.count { it.session.startedAt >= today },
                journalToday = todayLog.takeLast(3).reversed(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())
}

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onStartCapture: () -> Unit,
    onOpenSession: (Long) -> Unit,
    onOpenCompounds: () -> Unit,
    onCaptureCompound: (Long) -> Unit,
    onSearch: () -> Unit,
    onOpenJournal: () -> Unit = {},
    vm: HomeViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    LazyColumn(
        Modifier.fillMaxSize().background(scheme.background),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 24.dp),
    ) {
        item {
            // Hero: project, today, and the one big action.
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                    .background(Brush.linearGradient(listOf(scheme.primary, scheme.primary.copy(alpha = 0.82f))))
                    .statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Formats.today(), style = MaterialTheme.typography.labelLarge, color = scheme.onPrimary.copy(alpha = 0.8f))
                        Text(
                            state.project?.name ?: "", style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, "Search", tint = scheme.onPrimary) }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile("Photos today", state.photosToday.toString(), Modifier.weight(1f))
                    StatTile("Sessions today", state.sessionsToday.toString(), Modifier.weight(1f))
                    StatTile("Compounds", state.compounds.size.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(18.dp))
                val open = state.openSession
                CaptureButton(
                    title = if (open != null) "Resume capture" else "Start capture",
                    subtitle = if (open != null) "${open.code.ifBlank { open.compoundName ?: "Session" }} · ${open.photoCount} photos" else "Choose compound and parameters",
                    resume = open != null,
                    onClick = { if (open != null) onOpenSession(open.session.id) else onStartCapture() },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }

        item {
            SectionHeader("Compounds", Modifier.padding(horizontal = 20.dp)) {
                TextButton(onClick = onOpenCompounds) { Text("All") }
            }
        }
        item {
            if (state.compounds.isEmpty()) {
                Text(
                    "Add compounds as you go — you can create one straight from Capture setup.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(state.compounds, key = { it.id }) { c -> CompoundChipCard(c) { onCaptureCompound(c.id) } }
                }
            }
        }

        item {
            SectionHeader("Daily log", Modifier.padding(horizontal = 20.dp)) {
                TextButton(onClick = onOpenJournal) { Text("Open log") }
            }
        }
        item { DailyLogCard(state.journalToday, onOpenJournal, Modifier.padding(horizontal = 20.dp)) }

        item { SectionHeader("Recent sessions", Modifier.padding(horizontal = 20.dp)) }
        if (state.recentSessions.isEmpty()) {
            item {
                EmptyState(Icons.Outlined.Collections, "No sessions yet", "Start a capture session and your photos will appear here, grouped by when you took them.")
            }
        } else {
            items(state.recentSessions, key = { it.session.id }) { s ->
                SessionRow(s, onClick = { onOpenSession(s.session.id) }, modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp))
            }
        }
    }
}

@Composable
private fun DailyLogCard(entries: List<JournalEntryEntity>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onOpen, modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entries.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Book, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Nothing logged today yet. Sessions appear here automatically; tap to add your own notes.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else entries.forEach { e ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(Formats.time(e.occurredAt), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(48.dp))
                    Text(e.summary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = scheme.onPrimary.copy(alpha = 0.12f)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = scheme.onPrimary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = scheme.onPrimary.copy(alpha = 0.8f), maxLines = 1)
        }
    }
}

@Composable
private fun CaptureButton(title: String, subtitle: String, resume: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth().height(76.dp),
        shape = RoundedCornerShape(22.dp), color = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer,
        shadowElevation = 4.dp,
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.tertiary), contentAlignment = Alignment.Center) {
                Icon(if (resume) Icons.Filled.PlayArrow else Icons.Filled.CameraAlt, null, tint = scheme.onTertiary)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CompoundChipCard(c: CompoundWithStats, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = Modifier.width(150.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Science, null, tint = MaterialTheme.colorScheme.primary)
            Text(c.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.code.isNotBlank() && c.code != c.displayName) CodeBadge(c.code)
            Text("${c.photoCount} photos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SessionRow(s: SessionSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick, modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))) {
                if (s.coverUri != null) PhotoThumb(s.coverUri, Modifier.fillMaxSize())
                else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Collections, null, tint = MaterialTheme.colorScheme.outline)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(s.compoundName ?: "No compound", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.code.isNotBlank()) CodeBadge(s.code)
                Text(
                    "${Formats.relativeDay(s.session.startedAt)} · ${s.photoCount} photo${if (s.photoCount == 1) "" else "s"}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

