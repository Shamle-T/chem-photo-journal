package com.shamle.chemphotojournal.ui.review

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.db.CompoundEntity
import com.shamle.chemphotojournal.ui.components.SectionHeader

/** What a bulk edit does to one piece of metadata. KEEP leaves every photo's own value alone. */
enum class BulkMode(val label: String) { KEEP("Keep"), SET("Set"), CLEAR("Clear"), ADD("Add"), REMOVE("Remove"), REPLACE("Replace"), APPEND("Append") }

private class FieldEdit(val mode: BulkMode = BulkMode.KEEP, val optionIds: Set<Long> = emptySet(), val raw: String = "")

/**
 * Bulk metadata editor built on [MetadataPatch]: only the parts switched away from "Keep" are
 * written, so unrelated metadata on each selected photo is never touched.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BulkEditSheet(
    count: Int,
    compounds: List<CompoundEntity>,
    fields: List<FieldDefinition>,
    onDismiss: () -> Unit,
    onApply: (MetadataPatch) -> Unit,
) {
    var compoundMode by remember { mutableStateOf(BulkMode.KEEP) }
    var compoundId by remember { mutableStateOf<Long?>(null) }
    var batchMode by remember { mutableStateOf(BulkMode.KEEP) }
    var batch by remember { mutableStateOf("") }
    var noteMode by remember { mutableStateOf(BulkMode.KEEP) }
    var note by remember { mutableStateOf("") }
    val edits = remember { mutableStateMapOf<Long, FieldEdit>() }
    val editable = fields.filter { it.active && it.key != "components" }

    fun buildPatch(): MetadataPatch {
        val ops = editable.mapNotNull { f ->
            val e = edits[f.id] ?: return@mapNotNull null
            when (e.mode) {
                BulkMode.SET -> when {
                    f.dataType.isSelect -> if (e.optionIds.isEmpty()) null else FieldOp.Set(FieldValue(f.id, e.optionIds.toList()))
                    e.raw.isBlank() -> null
                    else -> FieldOp.Set(FieldValue(f.id, raw = e.raw.trim()))
                }
                BulkMode.CLEAR -> FieldOp.Clear(f.id)
                BulkMode.ADD -> if (e.optionIds.isEmpty()) null else FieldOp.AddOptions(f.id, e.optionIds)
                BulkMode.REMOVE -> if (e.optionIds.isEmpty()) null else FieldOp.RemoveOptions(f.id, e.optionIds)
                else -> null
            }
        }
        return MetadataPatch(
            compoundId = when (compoundMode) {
                BulkMode.SET -> compoundId?.let { MetadataPatch.Change<Long?>(it) }
                BulkMode.CLEAR -> MetadataPatch.Change<Long?>(null)
                else -> null
            },
            batch = when (batchMode) {
                BulkMode.SET -> batch.trim().takeIf { it.isNotEmpty() }?.let { MetadataPatch.Change<String?>(it) }
                BulkMode.CLEAR -> MetadataPatch.Change<String?>(null)
                else -> null
            },
            note = when (noteMode) {
                BulkMode.REPLACE -> MetadataPatch.NoteChange.Replace(note.trim().ifBlank { null })
                BulkMode.APPEND -> note.trim().takeIf { it.isNotEmpty() }?.let { MetadataPatch.NoteChange.Append(it) }
                else -> null
            },
            fieldOps = ops,
        )
    }

    val patch = buildPatch()
    val changes = listOfNotNull(patch.compoundId, patch.batch, patch.note).size + patch.fieldOps.size

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp)) {
            Text("Edit $count photo${if (count == 1) "" else "s"}", style = MaterialTheme.typography.titleLarge)
            Text(
                "Only what you switch away from Keep changes. Everything else on each photo stays as it is.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            SectionHeader("Compound")
            EditCard {
                ModeRow(listOf(BulkMode.KEEP, BulkMode.SET, BulkMode.CLEAR), compoundMode) { compoundMode = it }
                if (compoundMode == BulkMode.SET) {
                    if (compounds.isEmpty()) Hint("No compounds yet — add them from the Compounds tab.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (c in compounds) {
                            Choice(
                                label = if (c.displayName != c.code && c.code.isNotBlank()) "${c.displayName} · ${c.code}" else c.displayName.ifBlank { c.code },
                                selected = c.id == compoundId,
                            ) { compoundId = c.id }
                        }
                    }
                }
            }

            SectionHeader("Batch")
            EditCard {
                ModeRow(listOf(BulkMode.KEEP, BulkMode.SET, BulkMode.CLEAR), batchMode) { batchMode = it }
                if (batchMode == BulkMode.SET) OutlinedTextField(
                    value = batch, onValueChange = { batch = it }, singleLine = true,
                    placeholder = { Text("e.g. B3") }, modifier = Modifier.fillMaxWidth(),
                )
            }

            SectionHeader("Parameters & tags")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (f in editable) {
                    val e = edits[f.id] ?: FieldEdit()
                    val modes = if (f.dataType == FieldDataType.MULTI_SELECT) listOf(BulkMode.KEEP, BulkMode.ADD, BulkMode.REMOVE, BulkMode.SET, BulkMode.CLEAR)
                    else listOf(BulkMode.KEEP, BulkMode.SET, BulkMode.CLEAR)
                    EditCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            f.unit?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        ModeRow(modes, e.mode) { m -> edits[f.id] = FieldEdit(m, e.optionIds, e.raw) }
                        if (e.mode in setOf(BulkMode.SET, BulkMode.ADD, BulkMode.REMOVE)) {
                            FieldValueInput(f, e) { edits[f.id] = it }
                        }
                    }
                }
            }

            SectionHeader("Note")
            EditCard {
                ModeRow(listOf(BulkMode.KEEP, BulkMode.REPLACE, BulkMode.APPEND), noteMode) { noteMode = it }
                if (noteMode != BulkMode.KEEP) {
                    OutlinedTextField(
                        value = note, onValueChange = { note = it }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                        leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                        supportingText = {
                            Text(
                                if (noteMode == BulkMode.APPEND) "Added on a new line under each photo's own note"
                                else "Replaces each photo's note (leave empty to remove notes)"
                            )
                        },
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cancel") }
                Button(onClick = { onApply(patch) }, enabled = !patch.isEmpty, modifier = Modifier.weight(1.4f).height(52.dp)) {
                    Text(if (changes == 0) "No changes" else "Apply to $count photo${if (count == 1) "" else "s"}")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FieldValueInput(f: FieldDefinition, e: FieldEdit, onChange: (FieldEdit) -> Unit) {
    when (f.dataType) {
        FieldDataType.SINGLE_SELECT, FieldDataType.MULTI_SELECT -> {
            val options = f.options.filter { it.active }
            if (options.isEmpty()) Hint("No options yet — add them in Settings › Parameters")
            val single = f.dataType == FieldDataType.SINGLE_SELECT && e.mode == BulkMode.SET
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (o in options) {
                    val selected = o.id in e.optionIds
                    Choice(o.label + (o.code?.let { "  $it" } ?: ""), selected) {
                        val ids = when {
                            single -> if (selected) emptySet() else setOf(o.id)
                            selected -> e.optionIds - o.id
                            else -> e.optionIds + o.id
                        }
                        onChange(FieldEdit(e.mode, ids, e.raw))
                    }
                }
            }
        }
        FieldDataType.NUMBER, FieldDataType.TEXT -> OutlinedTextField(
            value = e.raw, onValueChange = { onChange(FieldEdit(e.mode, e.optionIds, it)) }, singleLine = true,
            placeholder = { Text(f.displayName) }, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = if (f.dataType == FieldDataType.NUMBER) KeyboardType.Decimal else KeyboardType.Text),
        )
        FieldDataType.BOOLEAN -> Row(verticalAlignment = Alignment.CenterVertically) {
            val on = e.raw.toBoolean()
            Text(if (on) "Yes" else "No", modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { onChange(FieldEdit(e.mode, e.optionIds, it.toString())) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeRow(modes: List<BulkMode>, selected: BulkMode, onSelect: (BulkMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        modes.forEachIndexed { i, m ->
            SegmentedButton(
                selected = m == selected, onClick = { onSelect(m) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = modes.size),
                icon = {},
                label = { Text(m.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) },
        leadingIcon = if (selected) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
    )
}

@Composable
private fun EditCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
