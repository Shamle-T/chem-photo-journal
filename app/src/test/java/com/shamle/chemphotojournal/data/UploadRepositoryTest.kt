package com.shamle.chemphotojournal.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shamle.chemphotojournal.core.upload.UploadEvent
import com.shamle.chemphotojournal.core.upload.UploadStatus
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.PhotoEntity
import com.shamle.chemphotojournal.data.db.ProjectEntity
import com.shamle.chemphotojournal.data.repo.History
import com.shamle.chemphotojournal.data.repo.UploadJournal
import com.shamle.chemphotojournal.data.repo.UploadRepository
import com.shamle.chemphotojournal.data.repo.UploadRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UploadRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var uploads: UploadRepository
    private var projectId = 0L
    private val photoIds = mutableListOf<Long>()

    @Before fun setUp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        uploads = UploadRepository(context, db, History(db))
        projectId = db.projects().insert(ProjectEntity(name = "Adhesives", namingTemplate = "{compound}", createdAt = 1, updatedAt = 1))
        repeat(3) { i ->
            photoIds += db.photos().insert(
                PhotoEntity(
                    projectId = projectId, sessionId = null, compoundId = null, mediaStoreUri = "content://media/external/images/media/${100 + i}",
                    localDisplayName = "ABC_0$i.jpg", capturedAt = 10L + i, importedAt = 10L + i, createdAt = 10L + i, updatedAt = 10L + i,
                )
            )
        }
    }

    @After fun tearDown() = db.close()

    private suspend fun enqueueAll(): List<Long> = uploads.enqueue(
        projectId, null, photoIds.mapIndexed { i, id -> UploadRequest(id, "drive_$i.jpg", 1000L * (i + 1), "image/jpeg") }, now = 50,
    )

    @Test fun enqueueCreatesQueuedRecordsInOrder() = runTest {
        val ids = enqueueAll()
        assertEquals(3, ids.size)
        val all = uploads.observeAll().first()
        assertEquals(3, all.size)
        assertTrue(all.all { it.record.status == UploadStatus.QUEUED.name })
        assertEquals("Adhesives", all.first().projectName)
        assertEquals(ids.first(), uploads.nextQueued()?.id)
        assertEquals(6000L, uploads.queuedBytes())
        assertEquals(3, uploads.observeActiveCount().first())
    }

    @Test fun progressCompleteAndLateEventsAreIgnored() = runTest {
        val id = enqueueAll().first()
        uploads.apply(id, UploadEvent.Start(1000, 60), folderId = "folder")
        uploads.apply(id, UploadEvent.SessionCreated("https://session"))
        uploads.apply(id, UploadEvent.Progress(400))
        var r = uploads.get(id)!!
        assertEquals(UploadStatus.UPLOADING.name, r.status)
        assertEquals(400L, r.bytesUploaded)
        assertEquals("folder", r.driveFolderId)
        assertEquals("https://session", r.sessionUri)
        uploads.apply(id, UploadEvent.Complete("file-1", "https://drive.google.com/file/d/file-1/view", 70))
        uploads.apply(id, UploadEvent.Progress(10)) // late tick
        r = uploads.get(id)!!
        assertEquals(UploadStatus.COMPLETED.name, r.status)
        assertEquals(1000L, r.bytesUploaded)
        assertEquals("file-1", r.driveFileId)
        assertNull(r.sessionUri)
        // The next queued upload is the second photo.
        assertEquals(photoIds[1], uploads.nextQueued()?.photoId)
    }

    @Test fun failThenRetryKeepsResumableSession() = runTest {
        val id = enqueueAll().first()
        uploads.apply(id, UploadEvent.Start(1000, 60))
        uploads.apply(id, UploadEvent.SessionCreated("https://session"))
        uploads.apply(id, UploadEvent.Progress(500))
        uploads.apply(id, UploadEvent.Fail("No internet connection"))
        var r = uploads.get(id)!!
        assertEquals(UploadStatus.FAILED.name, r.status)
        assertEquals("No internet connection", r.error)

        uploads.retry(id)
        r = uploads.get(id)!!
        assertEquals(UploadStatus.QUEUED.name, r.status)
        assertNull(r.error)
        assertEquals("https://session", r.sessionUri)
        assertEquals(500L, r.bytesUploaded)
    }

    @Test fun retryAllFailedAndCancel() = runTest {
        val ids = enqueueAll()
        uploads.failAllQueued("Reconnect Google Drive")
        assertEquals(3, db.uploads().withStatus(UploadStatus.FAILED.name).size)
        assertEquals(3, uploads.retryAllFailed())
        assertEquals(3, db.uploads().withStatus(UploadStatus.QUEUED.name).size)

        uploads.cancel(ids[0])
        assertTrue(uploads.isCancelled(ids[0]))
        assertEquals(ids[1], uploads.nextQueued()?.id)
        uploads.cancelAllActive()
        assertNull(uploads.nextQueued())
        assertEquals(0, uploads.observeActiveCount().first())
    }

    @Test fun interruptedUploadsAreRequeued() = runTest {
        val id = enqueueAll().first()
        uploads.apply(id, UploadEvent.Start(1000, 60))
        uploads.requeueInterrupted()
        assertEquals(UploadStatus.QUEUED.name, uploads.get(id)!!.status)
    }

    @Test fun batchWritesDailyLogEntry() = runTest {
        uploads.journalBatch(projectId, 2, "Chemistry Photo Journal / Adhesives")
        val entries = db.journal().observeRange(projectId, 0, Long.MAX_VALUE).first().map { it.eventType to it.summary }
        assertEquals(listOf(UploadJournal.PHOTOS_UPLOADED to "2 photos uploaded to Google Drive"), entries)
    }
}
