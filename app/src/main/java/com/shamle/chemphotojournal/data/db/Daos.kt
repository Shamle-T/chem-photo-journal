package com.shamle.chemphotojournal.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Insert suspend fun insert(p: ProjectEntity): Long
    @Update suspend fun update(p: ProjectEntity)
    @Query("SELECT * FROM projects WHERE id = :id") suspend fun get(id: Long): ProjectEntity?
    @Query("SELECT * FROM projects WHERE id = :id") fun observe(id: Long): Flow<ProjectEntity?>
    @Query("SELECT * FROM projects WHERE deletedAt IS NULL ORDER BY updatedAt DESC") fun observeAll(): Flow<List<ProjectEntity>>
}

data class CompoundWithStats(
    val id: Long,
    val projectId: Long,
    val displayName: String,
    val code: String,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val photoCount: Int,
    val lastActivity: Long?,
)

@Dao
interface CompoundDao {
    @Insert suspend fun insert(c: CompoundEntity): Long
    @Update suspend fun update(c: CompoundEntity)
    @Query("SELECT * FROM compounds WHERE id = :id") suspend fun get(id: Long): CompoundEntity?
    @Query("SELECT * FROM compounds WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY displayName COLLATE NOCASE")
    fun observeActive(projectId: Long): Flow<List<CompoundEntity>>
    @Query("SELECT * FROM compounds WHERE projectId = :projectId AND deletedAt IS NULL")
    suspend fun listActive(projectId: Long): List<CompoundEntity>

    @Query(
        """
        SELECT c.id, c.projectId, c.displayName, c.code, c.notes, c.createdAt, c.updatedAt,
            (SELECT COUNT(*) FROM photos p WHERE p.compoundId = c.id AND p.deletedAt IS NULL) AS photoCount,
            MAX(c.updatedAt, IFNULL((SELECT MAX(p.capturedAt) FROM photos p WHERE p.compoundId = c.id AND p.deletedAt IS NULL), 0)) AS lastActivity
        FROM compounds c
        WHERE c.projectId = :projectId AND c.deletedAt IS NULL
        ORDER BY lastActivity DESC
        """
    )
    fun observeWithStats(projectId: Long): Flow<List<CompoundWithStats>>
}

@Dao
interface FieldDao {
    @Insert suspend fun insertField(f: FieldDefinitionEntity): Long
    @Update suspend fun updateField(f: FieldDefinitionEntity)
    @Insert suspend fun insertOption(o: FieldOptionEntity): Long
    @Update suspend fun updateOption(o: FieldOptionEntity)
    @Update suspend fun updateOptions(o: List<FieldOptionEntity>)
    @Update suspend fun updateFields(f: List<FieldDefinitionEntity>)

    @Query("SELECT * FROM field_definitions WHERE projectId = :projectId ORDER BY sortOrder, id")
    fun observeFields(projectId: Long): Flow<List<FieldDefinitionEntity>>
    @Query("SELECT * FROM field_definitions WHERE projectId = :projectId ORDER BY sortOrder, id")
    suspend fun listFields(projectId: Long): List<FieldDefinitionEntity>
    @Query("SELECT * FROM field_definitions WHERE id = :id") suspend fun getField(id: Long): FieldDefinitionEntity?

    @Query("SELECT o.* FROM field_options o JOIN field_definitions f ON f.id = o.fieldId WHERE f.projectId = :projectId ORDER BY o.sortOrder, o.id")
    fun observeOptions(projectId: Long): Flow<List<FieldOptionEntity>>
    @Query("SELECT o.* FROM field_options o JOIN field_definitions f ON f.id = o.fieldId WHERE f.projectId = :projectId ORDER BY o.sortOrder, o.id")
    suspend fun listOptions(projectId: Long): List<FieldOptionEntity>
    @Query("SELECT * FROM field_options WHERE fieldId = :fieldId ORDER BY sortOrder, id")
    suspend fun listOptionsFor(fieldId: Long): List<FieldOptionEntity>
    @Query("SELECT * FROM field_options WHERE id = :id") suspend fun getOption(id: Long): FieldOptionEntity?
    @Query("SELECT COUNT(*) FROM field_definitions WHERE projectId = :projectId") suspend fun countFields(projectId: Long): Int
}

data class SessionSummary(
    @Embedded val session: CaptureSessionEntity,
    val compoundName: String?,
    val compoundCode: String?,
    val photoCount: Int,
    val coverUri: String?,
) {
    val code: String get() = session.codeOverride?.takeIf { it.isNotBlank() } ?: session.generatedCode
}

@Dao
interface SessionDao {
    @Query(
        """
        SELECT s.*, c.displayName AS compoundName, c.code AS compoundCode,
            (SELECT COUNT(*) FROM photos p WHERE p.sessionId = s.id AND p.deletedAt IS NULL) AS photoCount,
            (SELECT p.mediaStoreUri FROM photos p WHERE p.sessionId = s.id AND p.deletedAt IS NULL ORDER BY p.capturedAt DESC LIMIT 1) AS coverUri
        FROM capture_sessions s LEFT JOIN compounds c ON c.id = s.compoundId
        WHERE s.projectId = :projectId AND s.deletedAt IS NULL
        ORDER BY s.startedAt DESC LIMIT :limit
        """
    )
    fun observeSummaries(projectId: Long, limit: Int): Flow<List<SessionSummary>>

    @Insert suspend fun insert(s: CaptureSessionEntity): Long
    @Update suspend fun update(s: CaptureSessionEntity)
    @Query("SELECT * FROM capture_sessions WHERE id = :id") suspend fun get(id: Long): CaptureSessionEntity?
    @Query("SELECT * FROM capture_sessions WHERE id = :id") fun observe(id: Long): Flow<CaptureSessionEntity?>

    @Query("SELECT * FROM capture_sessions WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(projectId: Long, limit: Int): Flow<List<CaptureSessionEntity>>
    @Query("SELECT * FROM capture_sessions WHERE projectId = :projectId AND endedAt IS NULL AND deletedAt IS NULL ORDER BY startedAt DESC LIMIT 1")
    fun observeOpen(projectId: Long): Flow<CaptureSessionEntity?>

    @Insert suspend fun insertValues(v: List<SessionFieldValueEntity>)
    @Query("DELETE FROM session_field_values WHERE sessionId = :sessionId") suspend fun clearValues(sessionId: Long)
    @Query("SELECT * FROM session_field_values WHERE sessionId = :sessionId") suspend fun values(sessionId: Long): List<SessionFieldValueEntity>
    @Query("SELECT * FROM session_field_values WHERE sessionId = :sessionId") fun observeValues(sessionId: Long): Flow<List<SessionFieldValueEntity>>

    @Transaction
    suspend fun replaceValues(sessionId: Long, v: List<SessionFieldValueEntity>) {
        clearValues(sessionId)
        if (v.isNotEmpty()) insertValues(v)
    }
}

@Dao
interface PhotoDao {
    @Insert suspend fun insert(p: PhotoEntity): Long
    @Update suspend fun update(p: PhotoEntity)
    @Query("SELECT * FROM photos WHERE id = :id") suspend fun get(id: Long): PhotoEntity?
    @Query("SELECT * FROM photos WHERE id = :id") fun observe(id: Long): Flow<PhotoEntity?>
    @Query("SELECT * FROM photos WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY capturedAt DESC")
    fun observeForSession(sessionId: Long): Flow<List<PhotoEntity>>
    @Query("SELECT COUNT(*) FROM photos WHERE sessionId = :sessionId") suspend fun countForSession(sessionId: Long): Int
    @Query("SELECT * FROM photos WHERE projectId = :projectId AND deletedAt IS NULL ORDER BY capturedAt DESC")
    fun observeAll(projectId: Long): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM photos WHERE projectId = :projectId AND deletedAt IS NULL AND capturedAt >= :from ORDER BY capturedAt DESC")
    fun observeSince(projectId: Long, from: Long): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM photos WHERE compoundId = :compoundId AND deletedAt IS NULL ORDER BY capturedAt DESC LIMIT :limit")
    fun observeForCompound(compoundId: Long, limit: Int): Flow<List<PhotoEntity>>

    @Insert suspend fun insertValues(v: List<PhotoFieldValueEntity>)
    @Query("DELETE FROM photo_field_values WHERE photoId = :photoId") suspend fun clearValues(photoId: Long)
    @Query("SELECT * FROM photo_field_values WHERE photoId = :photoId") suspend fun values(photoId: Long): List<PhotoFieldValueEntity>
    @Query("SELECT * FROM photo_field_values WHERE photoId = :photoId") fun observeValues(photoId: Long): Flow<List<PhotoFieldValueEntity>>
    @Query("SELECT v.* FROM photo_field_values v JOIN photos p ON p.id = v.photoId WHERE p.projectId = :projectId AND p.deletedAt IS NULL")
    fun observeAllValues(projectId: Long): Flow<List<PhotoFieldValueEntity>>

    @Transaction
    suspend fun replaceValues(photoId: Long, v: List<PhotoFieldValueEntity>) {
        clearValues(photoId)
        if (v.isNotEmpty()) insertValues(v)
    }
}

@Dao
interface NoteDao {
    @Insert suspend fun insert(n: NoteEntity): Long
    @Query("SELECT * FROM notes WHERE projectId = :projectId AND deletedAt IS NULL")
    fun observeAll(projectId: Long): Flow<List<NoteEntity>>
}

@Dao
interface JournalDao {
    @Insert suspend fun insert(e: JournalEntryEntity): Long
    @Query("SELECT * FROM journal_entries WHERE projectId = :projectId AND deletedAt IS NULL AND occurredAt BETWEEN :from AND :to ORDER BY occurredAt")
    fun observeRange(projectId: Long, from: Long, to: Long): Flow<List<JournalEntryEntity>>
}

@Dao
interface AuditDao {
    @Insert suspend fun insert(e: AuditEventEntity): Long
    @Query("SELECT IFNULL(MAX(version), 0) FROM audit_events WHERE entityType = :type AND entityId = :id")
    suspend fun latestVersion(type: String, id: Long): Int
    @Query("SELECT * FROM audit_events WHERE entityType = :type AND entityId = :id ORDER BY version")
    suspend fun listFor(type: String, id: Long): List<AuditEventEntity>
    @Query("SELECT * FROM audit_events WHERE entityType = :type AND entityId = :id ORDER BY version DESC")
    fun observeFor(type: String, id: Long): Flow<List<AuditEventEntity>>
}
