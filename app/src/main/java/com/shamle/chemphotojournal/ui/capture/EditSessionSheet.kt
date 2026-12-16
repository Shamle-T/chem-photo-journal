package com.shamle.chemphotojournal.ui.capture

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.DefaultsChangeScope
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.DefaultsUpdateResult
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EditSessionState(
    val loaded: Boolean = false,
    val compounds: List<CompoundEntity> = emptyList(),
    val fields: List<FieldDefinition> = emptyList(),
    val form: SetupForm = SetupForm(),
    val code: CodeResult = CodeResult("", emptyList(), emptyList()),
    val photoCount: Int = 0,
)

/** Edits a session's defaults after it started (reachable from the active session and the review screen). */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class EditSessionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val projects: ProjectRepository,
    private val compounds: CompoundRepository,
    private val fields: FieldRepository,
    private val sessions: SessionRepository,
    photos: PhotoRepository,
) : ViewModel() {
    private val sessionId: Long = checkNotNull(savedState.get<Long>("sessionId"))
    private val form = MutableStateFlow<SetupForm?>(null)
    private val details = sessions.observe(sessionId).filterNotNull()

    val state = details.map { it.session.projectId }.flatMapLatest { pid ->
        combine(
            compounds.observeActive(pid), fields.observeFields(pid), projects.currentProject, form, photos.observeForSession(sessionId),
        ) { c, f, project, fm, ph ->
            val current = fm ?: SetupForm()
            val compound = current.compoundId?.let { id -> c.firstOrNull { it.id == id } }
            EditSessionState(
                loaded = fm != null, compounds = c, fields = f, form = current,
                code = sessions.generateCode(project?.namingTemplate.orEmpty(), compound, current.batch, f, current.values),
                photoCount = ph.size,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditSessionState())

    /** Loads the current defaults into the form each time the sheet opens. */
    fun load() = viewModelScope.launch {
        val d = sessions.defaults(sessionId) ?: return@launch
        form.value = SetupForm(
            compoundId = d.compoundId, batch = d.batch.orEmpty(), values = d.values,
            note = d.sharedNote.orEmpty(), applyNote = d.applyNoteToPhotos, codeOverride = d.codeOverride,
        )
    }

    fun selectCompound(id: Long?) = form.update { it?.copy(compoundId = id) }
    fun setBatch(v: String) = form.update { it?.copy(batch = v) }
    fun setValue(v: FieldValue) = form.update { it?.copy(values = it.values.with(v)) }
    fun setOverride(v: String?) = form.update { it?.copy(codeOverride = v) }

    fun save(scope: DefaultsChangeScope, onDone: (DefaultsUpdateResult) -> Unit) = viewModelScope.launch {
        val f = form.value ?: return@launch
        val result = sessions.updateDefaults(
            sessionId, SessionDraft(f.compoundId, f.batch, f.values, f.note, f.applyNote, f.codeOverride), scope,
        )
        onDone(result)
    }
}

fun DefaultsUpdateResult.message(scope: DefaultsChangeScope): String = when {
    scope == DefaultsChangeScope.FUTURE_ONLY || totalPhotos == 0 -> "Session updated — new photos will use these values"
    skippedPhotos == 0 -> "Session updated · $updatedPhotos of $totalPhotos photo${if (totalPhotos == 1) "" else "s"} changed"
    else -> "Session updated · $updatedPhotos changed · $skippedPhotos kept their own edited values"
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditSessionSheet(onDismiss: () -> Unit, onSaved: (String) -> Unit, vm: EditSessionViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var askScope by rememberSaveable { mutableStateOf(false) }
    var editCode by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.load() }
    val form = state.form

    fun save(scope: DefaultsChangeScope) {
        saving = true
        vm.save(scope) { r -> onSaved(r.message(scope)) }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        if (!state.loaded) {
            Row(Modifier.fillMaxWidth().padding(48.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            return@ModalBottomSheet
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Tune, null, tint = MaterialTheme.colorScheme.primary)
                Text("  Edit session", style = MaterialTheme.typography.titleLarge)
            }
            Text(
                "Changes the defaults new photos receive. You choose whether existing photos follow.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            SectionHeader("Compound")
            CompoundChips(state.compounds, form.compoundId, vm::selectCompound)

            SectionHeader("Batch")
            OutlinedTextField(
                value = form.batch, onValueChange = vm::setBatch, singleLine = true,
                placeholder = { Text("Optional, e.g. B3") }, modifier = Modifier.fillMaxWidth(),
            )

            SectionHeader("Parameters & tags")
            ParameterPicker(state.fields, form.values, vm::setValue, hiddenKeys = setOf("components"))

            SectionHeader("Experiment code") {
                if (form.codeOverride != null) TextButton(onClick = { vm.setOverride(null); editCode = false }) { Text("Use generated") }
                IconButton(onClick = { editCode = !editCode }) { Icon(Icons.Outlined.Edit, "Edit code manually") }
            }
            if (editCode) {
                OutlinedTextField(
                    value = form.codeOverride ?: state.code.code, onValueChange = { vm.setOverride(it) }, singleLine = true,
                    textStyle = CodeTextStyle, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Manual code. Generated: ${state.code.code.ifBlank { "—" }}") },
                )
            } else {
                CodeBadge(form.codeOverride ?: state.code.code, large = true)
                if (form.codeOverride != null) Text(
                    "Manual code · generated would be ${state.code.code.ifBlank { "—" }}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cancel") }
                Button(
                    onClick = { if (state.photoCount > 0) askScope = true else save(DefaultsChangeScope.FUTURE_ONLY) },
                    enabled = !saving, modifier = Modifier.weight(1f).height(52.dp),
                ) { Text("Save") }
            }
        }
    }

    if (askScope) {
        AlertDialog(
            onDismissRequest = { askScope = false },
            title = { Text("Update existing photos?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This session already has ${state.photoCount} photo${if (state.photoCount == 1) "" else "s"}.")
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            "Only values that still match the old session defaults change. Anything you edited on an individual photo is kept.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { askScope = false; save(DefaultsChangeScope.EXISTING_AND_FUTURE) }) { Text("Also update existing") }
            },
            dismissButton = {
                TextButton(onClick = { askScope = false; save(DefaultsChangeScope.FUTURE_ONLY) }) { Text("Only future photos") }
            },
        )
    }
}

/** Compound selector shared by the session and photo editors. Tap the selected chip again to clear it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompoundChips(compounds: List<CompoundEntity>, selectedId: Long?, onSelect: (Long?) -> Unit) {
    if (compounds.isEmpty()) {
        Text(
            "No compounds yet — add them from the Compounds tab.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in compounds) {
            val selected = c.id == selectedId
            FilterChip(
                selected = selected,
                onClick = { onSelect(if (selected) null else c.id) },
                label = { Text(if (c.displayName != c.code && c.code.isNotBlank()) "${c.displayName} · ${c.code}" else c.displayName) },
                leadingIcon = if (selected) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
            )
        }
    }
}
