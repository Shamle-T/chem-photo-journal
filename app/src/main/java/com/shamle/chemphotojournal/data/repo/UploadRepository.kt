package com.shamle.chemphotojournal.data.repo

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.shamle.chemphotojournal.core.upload.UploadEvent
import com.shamle.chemphotojournal.core.upload.UploadReducer
import com.shamle.chemphotojournal.core.upload.UploadState
import com.shamle.chemphotojournal.core.upload.UploadStatus
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.UploadRecordEntity
import com.shamle.chemphotojournal.data.db.UploadWithPhoto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** A photo offered on the pre-upload screen; [sizeBytes] is null when the Gallery file is missing. */
data class UploadCandidate(val photo: PhotoEntity, val code: String, val projectName: String, val sizeBytes: Long?, val mimeType: String)

/** One photo the user picked on the pre-upload screen. */
data class UploadRequest(val photoId: Long, val uploadFilename: String, val totalBytes: Long, val mimeType: String)

object UploadJournal {
    const val PHOTOS_UPLOADED = "PHOTOS_UPLOADED"
}

fun UploadRecordEntity.toState() = UploadState(
    status = UploadStatus.parse(status), bytesUploaded = bytesUploaded, totalBytes = totalBytes, error = error,
    attempts = attempts, driveFileId = driveFileId, webViewLink = webViewLink, sessionUri = sessionUri,
    startedAt = startedAt, completedAt = completedAt,
)

fun UploadRecordEntity.withState(s: UploadState) = copy(
    status = s.status.name, bytesUploaded = s.bytesUploaded, totalBytes = s.totalBytes, error = s.error,
    attempts = s.attempts, driveFileId = s.driveFileId, webViewLink = s.webViewLink, sessionUri = s.sessionUri,
    startedAt = s.startedAt, completedAt = s.completedAt,
)

/**
 * The upload queue. Every status change goes through the pure [UploadReducer], so the rules for
 * cancel / retry / late progress live in one tested place.
 */
@Singleton
class UploadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val history: History,
) {
    private val dao get() = db.uploads()

    /** Loads the selected, non-deleted photos with their current file size and type. */
    suspend fun candidates(photoIds: List<Long>): List<UploadCandidate> = withContext(Dispatchers.IO) {
        val names = mutableMapOf<Long, String>()
        photoIds.mapNotNull { db.photos().get(it) }.filter { it.deletedAt == null }.map { p ->
            val uri = Uri.parse(p.mediaStoreUri)
            val size = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }
                .getOrNull()?.takeIf { it >= 0 }
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "image/jpeg"
            val projectName = names.getOrPut(p.projectId) { db.projects().get(p.projectId)?.name ?: "Project" }
            UploadCandidate(p, p.codeOverride ?: p.generatedCode, projectName, size, mime)
        }
    }

    fun observeAll(): Flow<List<UploadWithPhoto>> = dao.observeAll()
    fun observeActiveCount(): Flow<Int> = dao.observeActiveCount()

    suspend fun enqueue(projectId: Long, driveFolderId: String?, requests: List<UploadRequest>, now: Long = System.currentTimeMillis()): List<Long> {
        if (requests.isEmpty()) return emptyList()
        return dao.insertAll(
            requests.map {
                UploadRecordEntity(
                    photoId = it.photoId, projectId = projectId, driveFolderId = driveFolderId,
                    uploadFilename = it.uploadFilename, status = UploadStatus.QUEUED.name,
                    totalBytes = it.totalBytes, mimeType = it.mimeType, queuedAt = now,
                )
            }
        )
    }

    suspend fun get(id: Long): UploadRecordEntity? = dao.get(id)
    suspend fun nextQueued(): UploadRecordEntity? = dao.nextQueued()
    suspend fun queuedBytes(): Long = dao.queuedBytes()
    suspend fun isCancelled(id: Long): Boolean = dao.status(id) == UploadStatus.CANCELLED.name

    /** Applies [event] atomically and returns the updated record (unchanged if the transition is invalid). */
    suspend fun apply(id: Long, event: UploadEvent, folderId: String? = null): UploadRecordEntity? = db.withTransaction {
        val current = dao.get(id) ?: return@withTransaction null
        val next = UploadReducer.reduce(current.toState(), event)
        val updated = current.withState(next).let { if (folderId != null) it.copy(driveFolderId = folderId) else it }
        if (updated != current) dao.update(updated)
        updated
    }

    suspend fun cancel(id: Long) = apply(id, UploadEvent.Cancel)
    suspend fun retry(id: Long) = apply(id, UploadEvent.Retry)

    suspend fun retryAllFailed(): Int {
        val failed = dao.withStatus(UploadStatus.FAILED.name)
        failed.forEach { apply(it.id, UploadEvent.Retry) }
        return failed.size
    }

    suspend fun cancelAllActive() {
        (dao.withStatus(UploadStatus.QUEUED.name) + dao.withStatus(UploadStatus.UPLOADING.name)).forEach { apply(it.id, UploadEvent.Cancel) }
    }

    /** After a process death, uploads left "uploading" go back into the queue (keeping their session). */
    suspend fun requeueInterrupted() {
        dao.withStatus(UploadStatus.UPLOADING.name).forEach { apply(it.id, UploadEvent.Requeue) }
    }

    /** Fails everything still queued, e.g. when Drive authorization is missing. */
    suspend fun failAllQueued(message: String) {
        dao.withStatus(UploadStatus.QUEUED.name).forEach { apply(it.id, UploadEvent.Fail(message)) }
    }

    suspend fun journalBatch(projectId: Long, count: Int, destination: String) {
        if (count <= 0) return
        history.journal(
            projectId, UploadJournal.PHOTOS_UPLOADED,
            "$count ${if (count == 1) "photo" else "photos"} uploaded to Google Drive",
            body = destination,
        )
    }
}
