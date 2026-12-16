package com.shamle.chemphotojournal.ui.compounds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.ui.theme.CodeTextStyle

data class CompoundForm(val name: String = "", val code: String = "", val notes: String = "")

/**
 * Add/edit a compound. Component chips append their code to the compound code, so
 * "ADAS" + "DA" builds "ADASDA" in two taps; the code stays freely editable.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompoundEditorSheet(
    title: String,
    initial: CompoundForm,
    components: List<FieldOption>,
    onDismiss: () -> Unit,
    onSave: (CompoundForm) -> Unit,
    onDelete: (() -> Unit)? = null,
    onHistory: (() -> Unit)? = null,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var code by rememberSaveable { mutableStateOf(initial.code) }
    var notes by rememberSaveable { mutableStateOf(initial.notes) }
    var parts by rememberSaveable { mutableStateOf(listOf<String>()) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).imePadding().navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = code, onValueChange = { code = it.uppercase().filterNot(Char::isWhitespace) },
                label = { Text("Compound code") }, singleLine = true, textStyle = CodeTextStyle,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                trailingIcon = if (code.isNotEmpty()) {
                    {
                        IconButton(onClick = {
                            val last = parts.lastOrNull()
                            code = if (last != null && code.endsWith(last)) { parts = parts.dropLast(1); code.dropLast(last.length) } else code.dropLast(1)
                        }) { Icon(Icons.AutoMirrored.Outlined.Backspace, "Remove last part") }
                    }
                } else null,
                modifier = Modifier.fillMaxWidth(),
            )
            if (components.isNotEmpty()) {
                Text("Tap components to build the code", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in components) {
                        val piece = c.code ?: continue
                        AssistChip(
                            onClick = { code += piece; parts = parts + piece },
                            label = { Text(if (c.label != piece) "$piece · ${c.label}" else piece) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Display name (optional)") },
                placeholder = { Text("Defaults to the code") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
                if (onDelete != null) OutlinedButton(onClick = onDelete) { Text("Move to recycle bin") }
                if (onHistory != null) TextButton(onClick = onHistory) { Text("History") }
                Spacer(Modifier.weight(1f).width(8.dp))
                Button(
                    onClick = { onSave(CompoundForm(name, code, notes)) },
                    enabled = code.isNotBlank() || name.isNotBlank(),
                ) { Text("Save") }
            }
        }
    }
}
