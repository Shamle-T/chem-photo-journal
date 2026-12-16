package com.shamle.chemphotojournal.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.shamle.chemphotojournal.core.codegen.CodeContext
import com.shamle.chemphotojournal.core.codegen.CodeGenerator
import com.shamle.chemphotojournal.core.codegen.CodeTemplate
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.data.db.ProjectEntity
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.ProjectRepository
import com.shamle.chemphotojournal.ui.components.CodeBadge
import com.shamle.chemphotojournal.ui.components.SectionHeader
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TemplateViewModel @Inject constructor(private val projects: ProjectRepository, fields: FieldRepository) : ViewModel() {
    val data = projects.currentProjectId.filterNotNull().flatMapLatest { pid ->
        combine(projects.currentProject, fields.observeFields(pid)) { p, f -> p to f }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as Pair<ProjectEntity?, List<FieldDefinition>>?)

    fun save(template: String) = viewModelScope.launch {
        data.value?.first?.let { projects.update(it.copy(namingTemplate = template.trim())) }
    }
}

/** Sample values for the preview: the first option that has a code, for every select field. */
private fun sampleValues(fields: List<FieldDefinition>) = fields.filter { it.active && it.dataType.isSelect }.mapNotNull { f ->
    f.options.firstOrNull { it.active && it.code != null }?.let { FieldValue(f.id, listOf(it.id)) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TemplateScreen(onBack: () -> Unit, vm: TemplateViewModel = hiltViewModel()) {
    val data by vm.data.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(data?.first?.namingTemplate) { if (text == null) text = data?.first?.namingTemplate }
    val fields = data?.second.orEmpty()
    val template = text.orEmpty()
    val preview = CodeGenerator.generate(template, CodeContext("ADASDA", "B1", fields, sampleValues(fields)))

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Naming template") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp)) {
            Text(
                "Write the code pattern with {tokens}. Each token is replaced by the short code of the selected option; empty tokens are skipped and extra dashes removed.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionHeader("Template")
            OutlinedTextField(value = template, onValueChange = { text = it }, textStyle = CodeTextStyle, modifier = Modifier.fillMaxWidth())
            SectionHeader("Insert token")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(CodeTemplate.COMPOUND, CodeTemplate.BATCH) + fields.filter { it.active }.map { it.key }).forEach { key ->
                    AssistChip(onClick = { text = template + "{$key}" }, label = { Text("{$key}", style = CodeTextStyle) })
                }
            }
            SectionHeader("Preview")
            CodeBadge(preview.code, large = true)
            Text(
                "Sample: compound ADASDA, batch B1, first coded option of each parameter.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
            preview.warnings.filter { it.startsWith("Unknown") }.forEach {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { text = CodeTemplate.DEFAULT }) { Text("Reset to default") }
                Button(onClick = { vm.save(template); onBack() }, enabled = template.isNotBlank() && template != data?.first?.namingTemplate) { Text("Save") }
            }
            Text(
                "Changing the template affects new sessions only. Existing photos keep the code they were captured with.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
