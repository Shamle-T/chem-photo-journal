package com.shamle.chemphotojournal.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.model.FieldCategory
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.MetaPill
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

fun FieldDataType.label() = when (this) {
    FieldDataType.SINGLE_SELECT -> "Single choice"
    FieldDataType.MULTI_SELECT -> "Multiple choice"
    FieldDataType.NUMBER -> "Number"
    FieldDataType.TEXT -> "Text"
    FieldDataType.BOOLEAN -> "Yes / no"
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ParametersViewModel @Inject constructor(projects: ProjectRepository, private val fields: FieldRepository) : ViewModel() {
    private val projectId = projects.currentProjectId.filterNotNull()
    val items = projectId.flatMapLatest { fields.observeFields(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun add(name: String, category: FieldCategory, type: FieldDataType, unit: String, then: (Long) -> Unit) = viewModelScope.launch {
        then(fields.addField(projectId.first(), name, category, type, unit))
    }
    fun move(id: Long, delta: Int) = viewModelScope.launch { fields.moveField(projectId.first(), id, delta) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ParametersScreen(onBack: () -> Unit, onOpenField: (Long) -> Unit, vm: ParametersViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Parameters & tags") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New parameter") }) },
    ) { inner ->
        LazyColumn(
            Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    "These drive the capture chips, the code generator and search. Rename, recode, reorder or deactivate anything — nothing is fixed.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(items, key = { it.id }) { f ->
                val i = items.indexOf(f)
                FieldCard(f, onClick = { onOpenField(f.id) }, onUp = if (i > 0) { { vm.move(f.id, -1) } } else null,
                    onDown = if (i < items.lastIndex) { { vm.move(f.id, 1) } } else null)
            }
        }
    }

    if (adding) NewFieldDialog(onDismiss = { adding = false }, onCreate = { n, c, t, u -> adding = false; vm.add(n, c, t, u, onOpenField) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldCard(f: FieldDefinition, onClick: () -> Unit, onUp: (() -> Unit)?, onDown: (() -> Unit)?) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.alpha(if (f.active) 1f else 0.55f)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(f.displayName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                    Text("  {${f.key}}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    listOfNotNull(f.dataType.label(), f.unit, if (!f.active) "inactive" else null).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val opts = f.options.filter { it.active }
                if (opts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    opts.take(8).forEach { MetaPill(if (it.code != null) "${it.label} = ${it.code}" else it.label) }
                    if (opts.size > 8) MetaPill("+${opts.size - 8}")
                }
            }
            Column {
                IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null) { Icon(Icons.Outlined.KeyboardArrowUp, "Move up") }
                IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null) { Icon(Icons.Outlined.KeyboardArrowDown, "Move down") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NewFieldDialog(onDismiss: () -> Unit, onCreate: (String, FieldCategory, FieldDataType, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var unit by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(FieldDataType.SINGLE_SELECT) }
    var category by rememberSaveable { mutableStateOf(FieldCategory.CUSTOM) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New parameter") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Type", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FieldDataType.entries.forEach { t -> FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label()) }) }
                }
                Text("Category", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FieldCategory.entries.forEach { c -> FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) }) }
                }
                OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Unit (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name, category, type, unit) }, enabled = name.isNotBlank()) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
