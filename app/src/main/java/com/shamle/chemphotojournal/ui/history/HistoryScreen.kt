package com.shamle.chemphotojournal.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.history.FieldChange
import com.shamle.chemphotojournal.core.history.JsonDiff
import com.shamle.chemphotojournal.data.db.AuditEventEntity
import com.shamle.chemphotojournal.data.repo.AuditAction
import com.shamle.chemphotojournal.data.repo.RestoreResult
import com.shamle.chemphotojournal.data.repo.VersionRepository
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import com.shamle.chemphotojournal.ui.components.MetaPill
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A restore the user still has to confirm. */
private data class PendingRestore(val event: AuditEventEntity, val useBefore: Boolean)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val versions: VersionRepository,
) : ViewModel() {
    private val type: String = checkNotNull(savedState.get<String>("entityType"))
    private val id: Long = checkNotNull(savedState.get<Long>("entityId"))

    val events = versions.observe(type, id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val label = kotlinx.coroutines.flow.MutableStateFlow("")
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init { viewModelScope.launch { label.value = versions.label(type, id) } }

    fun restore(event: AuditEventEntity, useBefore: Boolean) = viewModelScope.launch {
        _messages.send(
            when (val r = versions.restore(event, useBefore)) {
                RestoreResult.Done -> "Restored. The old version is kept in the history."
                RestoreResult.NoChange -> "Already identical to that version."
                is RestoreResult.Failed -> r.reason
            }
        )
    }
}

private fun actionLabel(action: String) = when (action) {
    AuditAction.CREATE -> "Created"
    AuditAction.UPDATE -> "Edited"
    AuditAction.DELETE -> "Moved to recycle bin"
    AuditAction.RESTORE -> "Restored from recycle bin"
    AuditAction.RESTORE_VERSION -> "Restored an earlier version"
    AuditAction.PURGE -> "Deleted permanently"
    else -> action.lowercase().replaceFirstChar { it.uppercase() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onBack: () -> Unit, vm: HistoryViewModel = hiltViewModel()) {
    val events by vm.events.collectAsStateWithLifecycle()
    val label by vm.label.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var pending by remember { mutableStateOf<PendingRestore?>(null) }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("History", style = MaterialTheme.typography.titleLarge)
                        if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        val list = events
        when {
            list == null -> Unit
            list.isEmpty() -> Column(Modifier.fillMaxSize().padding(inner)) {
                EmptyState(Icons.Outlined.History, "No history yet", "Every change to this item is recorded here, and nothing is ever removed from the record.")
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(inner),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.id }) { e ->
                    EventCard(e, isLatest = e.id == list.first().id, onRestore = { useBefore -> pending = PendingRestore(e, useBefore) })
                }
            }
        }
    }

    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { pending = null },
            icon = { Icon(Icons.Outlined.Restore, null) },
            title = { Text(if (p.useBefore) "Undo this change?" else "Restore this version?") },
            text = {
                Text(
                    (if (p.useBefore) "The item goes back to how it was before version ${p.event.version}." else "The item goes back to how it was after version ${p.event.version}.") +
                        " This is recorded as a new version; nothing in the history is deleted."
                )
            },
            confirmButton = { TextButton(onClick = { vm.restore(p.event, p.useBefore); pending = null }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EventCard(e: AuditEventEntity, isLatest: Boolean, onRestore: (useBefore: Boolean) -> Unit) {
    var expanded by rememberSaveable(e.id) { mutableStateOf(false) }
    val changes = remember(e.id) { JsonDiff.diff(e.beforeJson, e.afterJson, ignore = setOf("updatedAt")) }
    Card(
        onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetaPill("v${e.version}")
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(actionLabel(e.action), style = MaterialTheme.typography.titleSmall)
                    Text(Formats.dateTime(e.occurredAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isLatest) MetaPill("Current")
                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Hide changes" else "Show changes", Modifier.padding(start = 6.dp))
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider()
                    if (changes.isEmpty()) {
                        Text(
                            "No field values changed in this step.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else changes.forEach { ChangeRow(it, created = e.beforeJson == null) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (VersionRepository.canRestore(e, useBefore = false) && !isLatest) {
                            OutlinedButton(onClick = { onRestore(false) }, modifier = Modifier.height(44.dp)) {
                                Icon(Icons.Outlined.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Restore this version")
                            }
                        }
                        if (e.action == AuditAction.UPDATE && VersionRepository.canRestore(e, useBefore = true)) {
                            TextButton(onClick = { onRestore(true) }, modifier = Modifier.height(44.dp)) { Text("Undo this change") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(c: FieldChange, created: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(c.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (created) {
            Text(c.after ?: "—", style = MaterialTheme.typography.bodyMedium)
        } else Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f), modifier = Modifier.weight(1f)) {
                Text(
                    c.before ?: "—", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp),
                    textDecoration = if (c.before != null) TextDecoration.LineThrough else null,
                )
            }
            Text("→", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), modifier = Modifier.weight(1f)) {
                Text(c.after ?: "—", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
            }
        }
    }
}
