package com.shamle.chemphotojournal.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FieldEditViewModel @Inject constructor(
    savedState: SavedStateHandle,
    projects: ProjectRepository,
    private val fields: FieldRepository,
) : ViewModel() {
    val fieldId: Long = checkNotNull(savedState.get<Long>("fieldId"))
    val field = projects.currentProjectId.filterNotNull().flatMapLatest { fields.observeFields(it) }
        .map { list -> list.firstOrNull { it.id == fieldId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun editField(block: (com.shamle.chemphotojournal.data.db.FieldDefinitionEntity) -> com.shamle.chemphotojournal.data.db.FieldDefinitionEntity) =
        viewModelScope.launch { fields.getField(fieldId)?.let { fields.updateField(block(it)) } }

    fun rename(name: String) = editField { it.copy(displayName = name.trim().ifBlank { it.displayName }) }
    fun setUnit(unit: String) = editField { it.copy(unit = unit.trim().ifBlank { null }) }
    fun setShortCode(code: String) = editField { it.copy(shortCode = code.trim().ifBlank { null }) }
    fun setActive(active: Boolean) = editField { it.copy(active = active) }
    /** Only switching between single and multiple choice is offered; it never loses stored values. */
    fun setSelectType(type: FieldDataType) = editField { if (it.dataType.isSelect && type.isSelect) it.copy(dataType = type) else it }

    fun addOption(label: String, code: String) = viewModelScope.launch { fields.addOption(fieldId, label, code) }
    fun saveOption(o: FieldOption, label: String, code: String, active: Boolean) = viewModelScope.launch {
        fields.options(fieldId).firstOrNull { it.id == o.id }?.let { fields.updateOption(it.copy(label = label.ifBlank { it.label }, code = code, active = active)) }
    }
    fun moveOption(id: Long, delta: Int) = viewModelScope.launch { fields.moveOption(fieldId, id, delta) }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FieldEditScreen(onBack: () -> Unit, vm: FieldEditViewModel = hiltViewModel()) {
    val field by vm.field.collectAsStateWithLifecycle()
    var editingOption by rememberSaveable { mutableStateOf<Long?>(null) } // 0 = new
    var renaming by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(field?.displayName ?: "Parameter") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { TextButton(onClick = { renaming = true }) { Text("Rename") } },
            )
        },
    ) { inner ->
        val f = field ?: return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                Group {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Active", style = MaterialTheme.typography.titleSmall)
                                Text("Inactive parameters are hidden from capture but kept on old photos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = f.active, onCheckedChange = vm::setActive)
                        }
                        Text("Template token: {${f.key}}", style = CodeTextStyle, color = MaterialTheme.colorScheme.primary)
                        if (f.dataType.isSelect) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(FieldDataType.SINGLE_SELECT, FieldDataType.MULTI_SELECT).forEach { t ->
                                FilterChip(selected = f.dataType == t, onClick = { vm.setSelectType(t) }, label = { Text(t.label()) })
                            }
                        } else Text("Type: ${f.dataType.label()}", style = MaterialTheme.typography.bodyMedium)
                        UnitField(f, vm::setUnit)
                        if (f.dataType == FieldDataType.BOOLEAN) ShortCodeField(f, vm::setShortCode)
                    }
                }
            }
            if (f.dataType.isSelect) {
                item {
                    SectionHeader("Options") {
                        FilledTonalButton(onClick = { editingOption = 0 }) { Icon(Icons.Filled.Add, null); Text(" Add") }
                    }
                }
                itemsIndexed(f.options, key = { _, o -> o.id }) { i, o ->
                    Card(
                        onClick = { editingOption = o.id },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.padding(vertical = 4.dp).alpha(if (o.active) 1f else 0.5f),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    (o.code?.let { "Code $it" } ?: "No code yet") + if (!o.active) " · inactive" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (o.code == null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { vm.moveOption(o.id, -1) }, enabled = i > 0) { Icon(Icons.Outlined.KeyboardArrowUp, "Move up") }
                            IconButton(onClick = { vm.moveOption(o.id, 1) }, enabled = i < f.options.lastIndex) { Icon(Icons.Outlined.KeyboardArrowDown, "Move down") }
                        }
                    }
                }
            }
        }

        editingOption?.let { id ->
            val opt = f.options.firstOrNull { it.id == id }
            OptionDialog(opt, onDismiss = { editingOption = null }) { label, code, active ->
                if (opt == null) vm.addOption(label, code) else vm.saveOption(opt, label, code, active)
                editingOption = null
            }
        }
        if (renaming) {
            var name by rememberSaveable { mutableStateOf(f.displayName) }
            AlertDialog(
                onDismissRequest = { renaming = false }, title = { Text("Rename parameter") },
                text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
                confirmButton = { TextButton(onClick = { vm.rename(name); renaming = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun UnitField(f: FieldDefinition, onSave: (String) -> Unit) {
    var unit by rememberSaveable(f.id) { mutableStateOf(f.unit.orEmpty()) }
    OutlinedTextField(
        value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        trailingIcon = if (unit != f.unit.orEmpty()) { { TextButton(onClick = { onSave(unit) }) { Text("Save") } } } else null,
    )
}

@Composable
private fun ShortCodeField(f: FieldDefinition, onSave: (String) -> Unit) {
    var code by rememberSaveable(f.id) { mutableStateOf(f.shortCode.orEmpty()) }
    OutlinedTextField(
        value = code, onValueChange = { code = it }, label = { Text("Code when yes") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        trailingIcon = if (code != f.shortCode.orEmpty()) { { TextButton(onClick = { onSave(code) }) { Text("Save") } } } else null,
    )
}

@Composable
private fun OptionDialog(option: FieldOption?, onDismiss: () -> Unit, onSave: (String, String, Boolean) -> Unit) {
    var label by rememberSaveable { mutableStateOf(option?.label.orEmpty()) }
    var code by rememberSaveable { mutableStateOf(option?.code.orEmpty()) }
    var active by rememberSaveable { mutableStateOf(option?.active ?: true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (option == null) "New option" else "Edit option") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Short code (optional)") }, singleLine = true, textStyle = CodeTextStyle,
                    supportingText = { Text("Used in the experiment code. Leave empty if not confirmed.") })
                if (option != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Active", modifier = Modifier.weight(1f)); Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(label, code, active) }, enabled = label.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
