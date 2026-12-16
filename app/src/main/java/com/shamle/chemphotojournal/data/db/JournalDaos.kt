package com.shamle.chemphotojournal.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Edit/lookup queries for the daily log (Milestone 3). Inserts and day ranges live in [JournalDao]. */
@Dao
interface JournalEntryDao {
    @Query("SELECT * FROM journal_entries WHERE id = :id") suspend fun get(id: Long): JournalEntryEntity?
    @Update suspend fun update(e: JournalEntryEntity)

    @Query("SELECT COUNT(*) FROM photos WHERE projectId = :projectId AND deletedAt IS NULL AND capturedAt BETWEEN :from AND :to")
    fun observePhotoCount(projectId: Long, from: Long, to: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM capture_sessions WHERE projectId = :projectId AND deletedAt IS NULL AND startedAt BETWEEN :from AND :to")
    fun observeSessionCount(projectId: Long, from: Long, to: Long): Flow<Int>

    /** Distinct compounds that had a session started or a photo captured in the range. */
    @Query(
        """
        SELECT COUNT(DISTINCT compoundId) FROM (
            SELECT compoundId FROM photos WHERE projectId = :projectId AND deletedAt IS NULL AND capturedAt BETWEEN :from AND :to
            UNION ALL
            SELECT compoundId FROM capture_sessions WHERE projectId = :projectId AND deletedAt IS NULL AND startedAt BETWEEN :from AND :to
        )
        """
    )
    fun observeCompoundCount(projectId: Long, from: Long, to: Long): Flow<Int>
}

/** Everything that sits in the recycle bin (deletedAt != null) and permanent removal. */
@Dao
interface RecycleDao {
    @Query("SELECT * FROM photos WHERE projectId = :projectId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observePhotos(projectId: Long): Flow<List<PhotoEntity>>
    @Query("SELECT * FROM compounds WHERE projectId = :projectId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeCompounds(projectId: Long): Flow<List<CompoundEntity>>
    @Query("SELECT * FROM capture_sessions WHERE projectId = :projectId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeSessions(projectId: Long): Flow<List<CaptureSessionEntity>>
    @Query("SELECT * FROM journal_entries WHERE projectId = :projectId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeJournal(projectId: Long): Flow<List<JournalEntryEntity>>

    @Query("DELETE FROM photos WHERE id = :id") suspend fun purgePhoto(id: Long)
    @Query("DELETE FROM compounds WHERE id = :id") suspend fun purgeCompound(id: Long)
    @Query("DELETE FROM capture_sessions WHERE id = :id") suspend fun purgeSession(id: Long)
    @Query("DELETE FROM journal_entries WHERE id = :id") suspend fun purgeJournal(id: Long)
}
