package com.shamle.chemphotojournal.data.drive

import android.content.Context
import android.net.Uri
import com.shamle.chemphotojournal.core.drive.DriveFolderResolver
import com.shamle.chemphotojournal.core.drive.DriveHttpException
import com.shamle.chemphotojournal.core.upload.ResumableProtocol
import com.shamle.chemphotojournal.core.upload.UploadEvent
import com.shamle.chemphotojournal.core.upload.UploadMessages
import com.shamle.chemphotojournal.core.upload.UploadStatus
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.UploadRecordEntity
import com.shamle.chemphotojournal.data.prefs.DrivePrefs
import com.shamle.chemphotojournal.data.repo.UploadRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** Live progress of the running batch, for the notification. */
data class BatchProgress(val current: Int, val total: Int, val percent: Int, val projectName: String) {
    val text: String get() = UploadMessages.progress(current, total, percent)
}

data class BatchSummary(val uploaded: Int, val failed: Int, val projectNames: List<String>, val authProblem: String?) {
    val destination: String get() = projectNames.singleOrNull() ?: "${projectNames.size} projects"
}

private class UploadCancelled : Exception("Cancelled")

/**
 * Processes the upload queue sequentially. Shared by the user-initiated job (API 34+) and the
 * dataSync foreground service (API 29–33). Only one batch runs at a time; uploads queued while a
 * batch runs are picked up by it.
 */
@Singleton
class UploadEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AppDatabase,
    private val uploads: UploadRepository,
    private val account: DriveAccount,
    private val http: DriveHttp,
    private val prefs: DrivePrefs,
) {
    private val runLock = Mutex()
    private val stateLock = Any()
    @Volatile private var running = false
    private var dirty = false
    private val cancelRequested = ConcurrentHashMap.newKeySet<Long>()

    /** True if a batch is running; it will pick up newly queued uploads, so no new job is needed. */
    fun claimRunningBatch(): Boolean = synchronized(stateLock) {
        if (running) dirty = true
        running
    }

    suspend fun cancel(id: Long) {
        cancelRequested += id
        uploads.cancel(id)
    }

    suspend fun cancelAll() {
        db.uploads().withStatus(UploadStatus.UPLOADING.name).forEach { cancelRequested += it.id }
        uploads.cancelAllActive()
    }

    suspend fun run(onProgress: (BatchProgress) -> Unit): BatchSummary = runLock.withLock {
        synchronized(stateLock) { running = true; dirty = false }
        try {
            withContext(Dispatchers.IO) { runBatch(onProgress) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BatchSummary(0, 0, emptyList(), "Upload stopped: ${describe(e)}")
        } finally {
            synchronized(stateLock) { running = false }
        }
    }

    private suspend fun runBatch(onProgress: (BatchProgress) -> Unit): BatchSummary {
        uploads.requeueInterrupted()
        var uploaded = 0
        var failed = 0
        val perProject = linkedMapOf<Long, Int>()
        val projectNames = linkedMapOf<Long, String>()
        val folders = mutableMapOf<Long, String>()

        val token = try {
            account.freshToken()
        } catch (e: DriveAuthException) {
            uploads.failAllQueued(e.message ?: "Google Drive is not connected")
            return BatchSummary(0, 0, emptyList(), e.message)
        }
        val tokenRef = TokenRef(token)

        while (true) {
            val record = uploads.nextQueued()
            if (record == null) {
                val again = synchronized(stateLock) { dirty.also { dirty = false } }
                if (again) continue else break
            }
            val project = db.projects().get(record.projectId)
            val projectName = project?.name ?: "Project"
            projectNames[record.projectId] = projectName
            val remaining = db.uploads().withStatus(UploadStatus.QUEUED.name).size
            val current = uploaded + failed + 1
            val total = current + remaining - 1
            onProgress(BatchProgress(current, total, 0, projectName))

            val ok = try {
                val folderId = folders[record.projectId] ?: withAuthRetry(tokenRef) { t ->
                    resolveFolder(t, record.projectId, projectName, project?.driveFolderId)
                }.also { folders[record.projectId] = it }
                uploadOne(record, folderId, tokenRef) { pct -> onProgress(BatchProgress(current, total, pct, projectName)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UploadCancelled) {
                false
            } catch (e: Exception) {
                uploads.apply(record.id, UploadEvent.Fail(describe(e)))
                false
            } finally {
                cancelRequested -= record.id
            }
            when {
                ok -> { uploaded++; perProject[record.projectId] = (perProject[record.projectId] ?: 0) + 1 }
                uploads.get(record.id)?.status == UploadStatus.FAILED.name -> failed++
            }
        }
        perProject.forEach { (projectId, count) ->
            uploads.journalBatch(projectId, count, UploadMessages.destination(projectNames[projectId] ?: "Project"))
        }
        return BatchSummary(uploaded, failed, perProject.keys.mapNotNull { projectNames[it] }, null)
    }

    private suspend fun resolveFolder(token: String, projectId: Long, projectName: String, storedFolderId: String?): String {
        val storedRoot = prefs.current().rootFolderId
        val resolved = runInterruptible { DriveFolderResolver(http.api(token)).resolve(storedRoot, projectId, projectName, storedFolderId) }
        if (resolved.rootId != storedRoot) prefs.setRootFolderId(resolved.rootId)
        if (resolved.projectFolderId != storedFolderId) {
            db.projects().get(projectId)?.let { db.projects().update(it.copy(driveFolderId = resolved.projectFolderId)) }
        }
        return resolved.projectFolderId
    }

    /** Returns true when the file is on Drive. */
    private suspend fun uploadOne(record: UploadRecordEntity, folderId: String, tokenRef: TokenRef, onPercent: (Int) -> Unit): Boolean {
        val uri = db.photos().get(record.photoId)?.mediaStoreUri?.let(Uri::parse)
            ?: throw IOException("The photo no longer exists in this app")
        val size = fileSize(uri) ?: throw IOException("The photo file is missing from the Gallery album")
        var rec = uploads.apply(record.id, UploadEvent.Start(size, System.currentTimeMillis()), folderId) ?: return false
        if (rec.status != UploadStatus.UPLOADING.name) return false

        val sent = AtomicLong(rec.bytesUploaded)
        val id = record.id
        return coroutineScope {
            // Progress is written to Room a few times a second, not on every buffer.
            val ticker = launch {
                var last = -1L
                while (isActive) {
                    delay(400)
                    val now = sent.get()
                    if (now != last) {
                        last = now
                        uploads.apply(id, UploadEvent.Progress(now))
                        onPercent(if (size > 0) ((now * 100) / size).toInt() else 0)
                    }
                }
            }
            try {
                var session = rec.sessionUri
                var offset = rec.bytesUploaded
                var errors = 0
                var done: ChunkResult.Done? = null
                while (done == null) {
                    if (id in cancelRequested || uploads.isCancelled(id)) throw UploadCancelled()
                    try {
                        if (session == null) {
                            session = withAuthRetry(tokenRef) { t -> runInterruptible { http.startResumable(t, rec.uploadFilename, folderId, rec.mimeType, size) } }
                            rec = uploads.apply(id, UploadEvent.SessionCreated(session)) ?: rec
                            offset = 0
                        } else if (errors > 0 || (offset > 0 && offset == rec.bytesUploaded)) {
                            // Resync with Drive after an error or when resuming an older session.
                            when (val r = withAuthRetry(tokenRef) { t -> runInterruptible { http.queryResumable(t, session!!, size) } }) {
                                is ChunkResult.Done -> { done = r; continue }
                                is ChunkResult.Incomplete -> offset = r.nextOffset
                            }
                        }
                        sent.set(offset)
                        val length = ResumableProtocol.chunkSize(offset, size)
                        val currentSession = session!!
                        val result = withAuthRetry(tokenRef) { t ->
                            runInterruptible {
                                openAt(uri, offset).use { input ->
                                    http.putChunk(t, currentSession, input, offset, length, size) { pos ->
                                        if (id in cancelRequested) throw UploadCancelled()
                                        sent.set(pos)
                                    }
                                }
                            }
                        }
                        when (result) {
                            is ChunkResult.Done -> done = result
                            is ChunkResult.Incomplete -> { offset = result.nextOffset; errors = 0 }
                        }
                    } catch (e: DriveHttpException) {
                        if (ResumableProtocol.isSessionExpired(e.code) && session != null) {
                            session = null
                            uploads.apply(id, UploadEvent.ResetSession)
                            if (++errors > 3) throw e
                        } else if (ResumableProtocol.isTransient(e.code) && errors < 5) {
                            delay(ResumableProtocol.backoffMillis(errors++))
                        } else throw e
                    } catch (e: IOException) {
                        if (errors >= 5) throw e
                        delay(ResumableProtocol.backoffMillis(errors++))
                    }
                }
                val d = done!!
                sent.set(size)
                uploads.apply(id, UploadEvent.Progress(size))
                uploads.apply(id, UploadEvent.Complete(d.fileId, d.webViewLink, System.currentTimeMillis()))
                onPercent(100)
                true
            } catch (e: UploadCancelled) {
                uploads.get(id)?.sessionUri?.let { s -> runCatching { runInterruptible { http.cancelSession(tokenRef.value, s) } } }
                uploads.cancel(id)
                false
            } finally {
                ticker.cancel()
            }
        }
    }

    private class TokenRef(var value: String)

    /** Runs [block]; on a 401 gets a fresh token once and tries again. */
    private suspend fun <T> withAuthRetry(ref: TokenRef, block: suspend (String) -> T): T = try {
        block(ref.value)
    } catch (e: DriveHttpException) {
        if (e.code != 401) throw e
        account.invalidate(ref.value)
        ref.value = account.freshToken()
        block(ref.value)
    }

    private fun fileSize(uri: Uri): Long? = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
    }.getOrNull()?.takeIf { it >= 0 }

    private fun openAt(uri: Uri, offset: Long): InputStream {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read the photo file")
        var remaining = offset
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped <= 0) {
                if (input.read() < 0) { input.close(); throw IOException("The photo file is shorter than expected") }
                remaining--
            } else remaining -= skipped
        }
        return input
    }

    private fun describe(e: Exception): String = when (e) {
        is DriveAuthException -> e.message ?: "Google Drive is not connected"
        is DriveHttpException -> e.message ?: "Google Drive error ${e.code}"
        is java.net.UnknownHostException -> "No internet connection"
        is java.net.SocketTimeoutException -> "The connection timed out"
        is IOException -> e.message ?: "Network error"
        else -> e.message ?: e.javaClass.simpleName
    }
}
