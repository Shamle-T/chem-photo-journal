package com.shamle.chemphotojournal.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.codegen.CodeResult
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.ui.compounds.CompoundEditorSheet
import com.shamle.chemphotojournal.ui.compounds.CompoundForm
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.ParameterPicker
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.ui.components.with
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SetupForm(
    val compoundId: Long? = null,
    val batch: String = "",
    val values: List<FieldValue> = emptyList(),
    val note: String = "",
    val applyNote: Boolean = true,
    val codeOverride: String? = null,
)

data class SetupState(
    val compounds: List<CompoundEntity> = emptyList(),
    val fields: List<FieldDefinition> = emptyList(),
    val form: SetupForm = SetupForm(),
    val code: CodeResult = CodeResult("", emptyList(), emptyList()),
    val components: List<FieldOption> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CaptureSetupViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val projects: ProjectRepository,
    private val compounds: CompoundRepository,
    private val fields: FieldRepository,
    private val sessions: SessionRepository,
) : ViewModel() {
    private val form = MutableStateFlow(SetupForm(compoundId = savedState.get<Long>("compoundId")?.takeIf { it > 0 }))
    private val projectId = projects.currentProjectId.filterNotNull()

    init {
        // "Finish & next compound": keep the parameters of the previous session, clear the compound.
        val from = savedState.get<Long>("fromSession")?.takeIf { it > 0 }
        if (from != null) viewModelScope.launch {
            sessions.draftFrom(from)?.let { d ->
                form.update { it.copy(batch = d.batch.orEmpty(), values = d.values, note = d.sharedNote.orEmpty(), applyNote = d.applyNoteToPhotos) }
            }
        }
    }

    val state = projectId.flatMapLatest { pid ->
        combine(compounds.observeActive(pid), fields.observeFields(pid), projects.currentProject, form) { c, f, project, fm ->
            val compound = fm.compoundId?.let { id -> c.firstOrNull { it.id == id } }
            val code = sessions.generateCode(project?.namingTemplate.orEmpty(), compound, fm.batch, f, fm.values)
            SetupState(c, f, fm, code, f.firstOrNull { it.key == "components" && it.active }?.options?.filter { it.active }.orEmpty())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SetupState())

    fun selectCompound(id: Long?) = form.update { it.copy(compoundId = id) }
    fun setBatch(v: String) = form.update { it.copy(batch = v) }
    fun setValue(v: FieldValue) = form.update { it.copy(values = it.values.with(v)) }
    fun setNote(v: String) = form.update { it.copy(note = v) }
    fun setApplyNote(v: Boolean) = form.update { it.copy(applyNote = v) }
    fun setOverride(v: String?) = form.update { it.copy(codeOverride = v) }

    fun createCompound(f: CompoundForm) = viewModelScope.launch {
        val id = compounds.create(projectId.first(), f.name, f.code, f.notes)
        selectCompound(id)
    }

    suspend fun start(): Long {
        val f = form.value
        return sessions.start(
            projectId.first(),
            SessionDraft(f.compoundId, f.batch, f.values, f.note, f.applyNote, f.codeOverride),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureSetupScreen(onBack: () -> Unit, onStarted: (Long) -> Unit, vm: CaptureSetupViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var newCompound by rememberSaveable { mutableStateOf(false) }
    var editCode by rememberSaveable { mutableStateOf(false) }
    var starting by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val form = state.form

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Capture setup") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CodePreview(state, editCode, onToggleEdit = { editCode = !editCode }, onOverride = vm::setOverride)
                    Button(
                        onClick = { starting = true; scope.launch { onStarted(vm.start()) } },
                        enabled = !starting,
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary),
                    ) {
                        Icon(Icons.Filled.CameraAlt, null)
                        Text("  Start session", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp),
        ) {
            SectionHeader("Compound") {
                TextButton(onClick = { newCompound = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text(" New") }
            }
            if (state.compounds.isEmpty()) {
                Text("No compounds yet. Create one, or start without a compound and assign it later.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in state.compounds) {
                    val selected = c.id == form.compoundId
                    FilterChip(
                        selected = selected,
                        onClick = { vm.selectCompound(if (selected) null else c.id) },
                        label = { Text(if (c.displayName != c.code && c.code.isNotBlank()) "${c.displayName} · ${c.code}" else c.displayName) },
                        leadingIcon = if (selected) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    )
                }
            }

            SectionHeader("Batch")
            OutlinedTextField(
                value = form.batch, onValueChange = vm::setBatch, singleLine = true,
                placeholder = { Text("Optional, e.g. B3") }, modifier = Modifier.fillMaxWidth(),
            )

            SectionHeader("Parameters & tags")
            ParameterPicker(state.fields, form.values, vm::setValue, hiddenKeys = setOf("components"))

            SectionHeader("Session note")
            OutlinedTextField(
                value = form.note, onValueChange = vm::setNote, minLines = 2,
                placeholder = { Text("Optional — e.g. \"Fresh solvent, lid closed\"") }, modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Copy note onto every photo", style = MaterialTheme.typography.bodyLarge)
                    Text("Each photo can still be edited on its own", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = form.applyNote, onCheckedChange = vm::setApplyNote)
            }
            Row(Modifier.height(24.dp)) {}
        }
    }

    if (newCompound) {
        CompoundEditorSheet(
            title = "New compound", initial = CompoundForm(), components = state.components,
            onDismiss = { newCompound = false }, onSave = { vm.createCompound(it); newCompound = false },
        )
    }
}

@Composable
private fun CodePreview(state: SetupState, editing: Boolean, onToggleEdit: () -> Unit, onOverride: (String?) -> Unit) {
    val override = state.form.codeOverride
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Experiment code", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (override != null) TextButton(onClick = { onOverride(null) }) { Text("Use generated") }
            IconButton(onClick = onToggleEdit) { Icon(Icons.Outlined.Edit, "Edit code") }
        }
        if (editing) {
            OutlinedTextField(
                value = override ?: state.code.code, onValueChange = { onOverride(it) }, singleLine = true,
                textStyle = CodeTextStyle, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Manual override for this session. Generated: ${state.code.code.ifBlank { "—" }}") },
            )
        } else {
            CodeBadge(override ?: state.code.code, large = true)
        }
        if (state.code.warnings.isNotEmpty() && override == null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WarningAmber, null, Modifier.size(18.dp))
                    Text("  " + state.code.warnings.joinToString("; "), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

