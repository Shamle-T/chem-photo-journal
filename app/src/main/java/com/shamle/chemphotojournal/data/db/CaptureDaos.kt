package com.shamle.chemphotojournal.data.db

import androidx.room.Dao
import androidx.room.Query

/** Queries used by session review, moving photos and session soft-delete (Milestone 2). */
@Dao
interface CaptureDao {
    /** Every photo of a session, including ones in the recycle bin. */
    @Query("SELECT * FROM photos WHERE sessionId = :sessionId ORDER BY capturedAt")
    suspend fun allPhotosInSession(sessionId: Long): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE sessionId = :sessionId AND deletedAt IS NULL ORDER BY capturedAt")
    suspend fun activePhotosInSession(sessionId: Long): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE id IN (:ids)")
    suspend fun photosByIds(ids: List<Long>): List<PhotoEntity>
}
