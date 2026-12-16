package com.shamle.chemphotojournal.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        ProjectEntity::class, CompoundEntity::class, FieldDefinitionEntity::class, FieldOptionEntity::class,
        CaptureSessionEntity::class, SessionFieldValueEntity::class, PhotoEntity::class, PhotoFieldValueEntity::class,
        NoteEntity::class, JournalEntryEntity::class, AuditEventEntity::class, UploadRecordEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projects(): ProjectDao
    abstract fun compounds(): CompoundDao
    abstract fun fields(): FieldDao
    abstract fun sessions(): SessionDao
    abstract fun photos(): PhotoDao
    abstract fun notes(): NoteDao
    abstract fun journal(): JournalDao
    abstract fun audit(): AuditDao
    abstract fun journalEntries(): JournalEntryDao
    abstract fun recycle(): RecycleDao

    companion object {
        const val NAME = "chem_photo_journal.db"
    }
}
