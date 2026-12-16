package com.shamle.chemphotojournal.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** An upload row plus what the Upload Center shows next to it. */
data class UploadWithPhoto(
    @Embedded val record: UploadRecordEntity,
    val photoUri: String,
    val localName: String,
    val projectName: String?,
)

@Dao
interface UploadDao {
    @Insert suspend fun insertAll(records: List<UploadRecordEntity>): List<Long>
    @Update suspend fun update(record: UploadRecordEntity)
    @Query("SELECT * FROM upload_records WHERE id = :id") suspend fun get(id: Long): UploadRecordEntity?
    @Query("SELECT status FROM upload_records WHERE id = :id") suspend fun status(id: Long): String?

    @Query(
        """SELECT u.*, p.mediaStoreUri AS photoUri, p.localDisplayName AS localName, pr.name AS projectName
           FROM upload_records u JOIN photos p ON p.id = u.photoId LEFT JOIN projects pr ON pr.id = u.projectId
           ORDER BY u.queuedAt DESC, u.id DESC"""
    )
    fun observeAll(): Flow<List<UploadWithPhoto>>

    @Query("SELECT * FROM upload_records WHERE status = 'QUEUED' ORDER BY queuedAt, id LIMIT 1")
    suspend fun nextQueued(): UploadRecordEntity?

    @Query("SELECT * FROM upload_records WHERE status = :status ORDER BY queuedAt, id")
    suspend fun withStatus(status: String): List<UploadRecordEntity>

    @Query("SELECT COUNT(*) FROM upload_records WHERE status IN ('QUEUED', 'UPLOADING')")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(totalBytes - bytesUploaded), 0) FROM upload_records WHERE status = 'QUEUED'")
    suspend fun queuedBytes(): Long

    @Query("SELECT * FROM upload_records WHERE photoId = :photoId ORDER BY queuedAt DESC")
    fun observeForPhoto(photoId: Long): Flow<List<UploadRecordEntity>>
}
