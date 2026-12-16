package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.defaults.DefaultCatalog
import com.shamle.chemphotojournal.core.model.FieldDefinition
import com.shamle.chemphotojournal.core.model.FieldOption
import com.shamle.chemphotojournal.core.model.FieldValue

/** Builds FieldDefinitions with stable ids from the default catalog, as the app would seed them. */
object Fixtures {
    val fields: List<FieldDefinition> by lazy {
        var optId = 100L
        DefaultCatalog.fields.mapIndexed { i, seed ->
            val fid = (i + 1).toLong()
            FieldDefinition(
                id = fid, key = seed.key, displayName = seed.displayName, category = seed.category,
                dataType = seed.dataType, unit = seed.unit, sortOrder = i,
                options = seed.options.mapIndexed { j, o -> FieldOption(optId++, fid, o.label, o.code, j) },
            )
        }
    }

    fun field(key: String) = fields.first { it.key == key }
    fun opt(key: String, label: String) = field(key).options.first { it.label == label }
    fun pick(key: String, vararg labels: String) = FieldValue(field(key).id, labels.map { opt(key, it).id })
}
