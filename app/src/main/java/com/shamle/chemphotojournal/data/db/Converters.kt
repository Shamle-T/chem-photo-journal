package com.shamle.chemphotojournal.data.db

import androidx.room.TypeConverter
import com.shamle.chemphotojournal.core.model.FieldCategory
import com.shamle.chemphotojournal.core.model.FieldDataType

class Converters {
    @TypeConverter fun categoryToString(v: FieldCategory): String = v.name
    @TypeConverter fun stringToCategory(v: String): FieldCategory =
        runCatching { FieldCategory.valueOf(v) }.getOrDefault(FieldCategory.CUSTOM)

    @TypeConverter fun dataTypeToString(v: FieldDataType): String = v.name
    @TypeConverter fun stringToDataType(v: String): FieldDataType =
        runCatching { FieldDataType.valueOf(v) }.getOrDefault(FieldDataType.TEXT)
}
