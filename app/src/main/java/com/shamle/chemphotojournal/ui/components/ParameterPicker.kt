package com.shamle.chemphotojournal.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldValue

/**
 * Chips for every active parameter: one tap per choice, tap again to clear.
 * Shared by Capture Setup and photo editing so both behave identically.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParameterPicker(
    fields: List<FieldDefinition>,
    values: List<FieldValue>,
    onChange: (FieldValue) -> Unit,
    modifier: Modifier = Modifier,
    hiddenKeys: Set<String> = emptySet(),
) {
    val byField = values.associateBy { it.fieldId }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for (field in fields) {
            if (!field.active || field.key in hiddenKeys) continue
            val current = byField[field.id] ?: FieldValue(field.id)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(field.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    field.unit?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                when (field.dataType) {
                    FieldDataType.SINGLE_SELECT, FieldDataType.MULTI_SELECT -> {
                        val options = field.options.filter { it.active }
                        if (options.isEmpty()) {
                            Text("No options yet — add them in Settings › Parameters", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            for (opt in options) {
                                val selected = opt.id in current.optionIds
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val ids = when {
                                            field.dataType == FieldDataType.SINGLE_SELECT -> if (selected) emptyList() else listOf(opt.id)
                                            selected -> current.optionIds - opt.id
                                            else -> current.optionIds + opt.id
                                        }
                                        onChange(FieldValue(field.id, ids))
                                    },
                                    label = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(opt.label)
                                            opt.code?.let { code ->
                                                Text("  $code", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                                    } else null,
                                )
                            }
                        }
                    }
                    FieldDataType.NUMBER, FieldDataType.TEXT -> OutlinedTextField(
                        value = current.raw.orEmpty(),
                        onValueChange = { onChange(FieldValue(field.id, raw = it)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(field.displayName) },
                        keyboardOptions = KeyboardOptions(keyboardType = if (field.dataType == FieldDataType.NUMBER) KeyboardType.Decimal else KeyboardType.Text),
                    )
                    FieldDataType.BOOLEAN -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(if (current.raw.toBoolean()) "Yes" else "No", modifier = Modifier.weight(1f))
                        Switch(checked = current.raw.toBoolean(), onCheckedChange = { onChange(FieldValue(field.id, raw = it.toString())) })
                    }
                }
            }
        }
    }
}

/** Replace one field's value in a list. */
fun List<FieldValue>.with(value: FieldValue): List<FieldValue> =
    filterNot { it.fieldId == value.fieldId } + listOfNotNull(value.takeUnless { it.isEmpty })
