package com.shamle.chemphotojournal.data.repo

import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.model.FieldCategory
import com.shamle.chemphotojournal.core.model.FieldDataType
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.FieldDefinitionEntity
import com.shamle.chemphotojournal.data.db.FieldOptionEntity
import com.shamle.chemphotojournal.data.db.TargetType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** User-editable parameter/tag definitions and their options. Nothing is hard-coded. */
@Singleton
class FieldRepository @Inject constructor(
    private val db: AppDatabase,
    private val history: History,
) {
    fun observeFields(projectId: Long): Flow<List<FieldDefinition>> =
        combine(db.fields().observeFields(projectId), db.fields().observeOptions(projectId)) { f, o -> buildFieldModels(f, o) }

    suspend fun listFields(projectId: Long): List<FieldDefinition> =
        buildFieldModels(db.fields().listFields(projectId), db.fields().listOptions(projectId))

    suspend fun addField(projectId: Long, name: String, category: FieldCategory, dataType: FieldDataType, unit: String?): Long {
        val now = System.currentTimeMillis()
        val existing = db.fields().listFields(projectId)
        val key = uniqueKey(name, existing.map { it.key }.toSet())
        return db.withTransaction {
            val id = db.fields().insertField(
                FieldDefinitionEntity(
                    projectId = projectId, key = key, displayName = name.trim(), category = category, dataType = dataType,
                    unit = unit?.trim()?.ifBlank { null }, sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    createdAt = now, updatedAt = now,
                )
            )
            history.audit(projectId, TargetType.FIELD, id, AuditAction.CREATE, null, name)
            id
        }
    }

    suspend fun updateField(field: FieldDefinitionEntity) {
        val before = db.fields().getField(field.id) ?: return
        val after = field.copy(key = before.key, updatedAt = System.currentTimeMillis())
        db.withTransaction {
            db.fields().updateField(after)
            history.audit(before.projectId, TargetType.FIELD, field.id, AuditAction.UPDATE,
                history.json.encodeToString(FieldDefinitionEntity.serializer(), before),
                history.json.encodeToString(FieldDefinitionEntity.serializer(), after))
        }
    }

    suspend fun getField(id: Long) = db.fields().getField(id)
    suspend fun options(fieldId: Long) = db.fields().listOptionsFor(fieldId)

    suspend fun addOption(fieldId: Long, label: String, code: String?): Long {
        val field = db.fields().getField(fieldId) ?: return -1
        val existing = db.fields().listOptionsFor(fieldId)
        return db.withTransaction {
            val id = db.fields().insertOption(
                FieldOptionEntity(fieldId = fieldId, label = label.trim(), code = code?.trim()?.ifBlank { null },
                    sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1)
            )
            history.audit(field.projectId, "FIELD_OPTION", id, AuditAction.CREATE, null, label)
            id
        }
    }

    suspend fun updateOption(option: FieldOptionEntity) {
        val before = db.fields().getOption(option.id) ?: return
        val field = db.fields().getField(before.fieldId) ?: return
        val after = option.copy(label = option.label.trim(), code = option.code?.trim()?.ifBlank { null })
        db.withTransaction {
            db.fields().updateOption(after)
            history.audit(field.projectId, "FIELD_OPTION", option.id, AuditAction.UPDATE,
                history.json.encodeToString(FieldOptionEntity.serializer(), before),
                history.json.encodeToString(FieldOptionEntity.serializer(), after))
        }
    }

    /** Moves an option one place up (-1) or down (+1) and renumbers the list. */
    suspend fun moveOption(fieldId: Long, optionId: Long, delta: Int) {
        val list = db.fields().listOptionsFor(fieldId).toMutableList()
        val i = list.indexOfFirst { it.id == optionId }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        db.fields().updateOptions(list.mapIndexed { idx, o -> o.copy(sortOrder = idx) })
    }

    suspend fun moveField(projectId: Long, fieldId: Long, delta: Int) {
        val list = db.fields().listFields(projectId).toMutableList()
        val i = list.indexOfFirst { it.id == fieldId }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        db.fields().updateFields(list.mapIndexed { idx, f -> f.copy(sortOrder = idx) })
    }

    companion object {
        fun uniqueKey(name: String, taken: Set<String>): String {
            val base = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "field" }
            if (base !in taken && base !in setOf("compound", "batch")) return base
            var n = 2
            while ("${base}_$n" in taken) n++
            return "${base}_$n"
        }
    }
}
