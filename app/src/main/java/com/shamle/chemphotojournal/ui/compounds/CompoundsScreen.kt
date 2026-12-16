package com.shamle.chemphotojournal.ui.compounds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.data.db.CompoundWithStats
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.EmptyState
import com.shamle.chemphotojournal.ui.components.Formats
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CompoundsViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val compounds: CompoundRepository,
    fields: FieldRepository,
) : ViewModel() {
    private val projectId = projects.currentProjectId.filterNotNull()

    val items = projectId.flatMapLatest { compounds.observeWithStats(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val components = projectId.flatMapLatest { fields.observeFields(it) }
        .map { list -> list.firstOrNull { it.key == "components" && it.active }?.options?.filter { it.active }.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<FieldOption>())

    fun save(id: Long?, form: CompoundForm) = viewModelScope.launch {
        if (id == null) compounds.create(projectId.first(), form.name, form.code, form.notes)
        else compounds.get(id)?.let { compounds.update(it.copy(displayName = form.name, code = form.code, notes = form.notes)) }
    }

    fun delete(id: Long) = viewModelScope.launch { compounds.softDelete(id) }
    fun restore(id: Long) = viewModelScope.launch { compounds.restore(id) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompoundsScreen(contentPadding: PaddingValues, onCapture: (Long) -> Unit, onHistory: (Long) -> Unit = {}, vm: CompoundsViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val components by vm.components.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<Long?>(null) } // -1 = new
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection).padding(contentPadding),
        contentWindowInsets = WindowInsets(0),
        topBar = { LargeTopAppBar(title = { Text("Compounds") }, scrollBehavior = scroll) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { editing = -1 }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New compound") })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        val list = items
        when {
            list == null -> Unit
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(inner)) {
                EmptyState(Icons.Outlined.Science, "No compounds yet", "Add the compounds you photograph. Codes are built from your component dictionary and stay editable.")
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = inner.calculateTopPadding(), bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.id }) { c ->
                    CompoundCard(c, onClick = { editing = c.id }, onCapture = { onCapture(c.id) })
                }
            }
        }
    }

    editing?.let { id ->
        val existing = items?.firstOrNull { it.id == id }
        CompoundEditorSheet(
            title = if (existing == null) "New compound" else "Edit compound",
            initial = existing?.let { CompoundForm(it.displayName.takeIf { n -> n != it.code }.orEmpty(), it.code, it.notes.orEmpty()) } ?: CompoundForm(),
            components = components,
            onDismiss = { editing = null },
            onSave = { vm.save(existing?.id, it); editing = null },
            onHistory = existing?.let { { editing = null; onHistory(it.id) } },
            onDelete = existing?.let {
                {
                    editing = null
                    vm.delete(it.id)
                    scope.launch {
                        val r = snackbar.showSnackbar("${it.displayName} moved to recycle bin", "Undo", duration = SnackbarDuration.Long)
                        if (r == SnackbarResult.ActionPerformed) vm.restore(it.id)
                    }
                }
            },
        )
    }
}

@Composable
private fun CompoundCard(c: CompoundWithStats, onClick: () -> Unit, onCapture: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Outlined.Science, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(10.dp).size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (c.code.isNotBlank() && c.code != c.displayName) CodeBadge(c.code)
                Text(
                    buildString {
                        append("${c.photoCount} photo${if (c.photoCount == 1) "" else "s"}")
                        c.lastActivity?.takeIf { it > 0 }?.let { append(" · ${Formats.relativeDay(it)}") }
                    },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = onCapture) { Icon(Icons.Outlined.CameraAlt, "Capture ${c.displayName}") }
        }
    }
}
