package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.upload.ResumableProtocol
import com.shamle.chemphotojournal.core.upload.UploadEvent
import com.shamle.chemphotojournal.core.upload.UploadMessages
import com.shamle.chemphotojournal.core.upload.UploadNames
import com.shamle.chemphotojournal.core.upload.UploadReducer
import com.shamle.chemphotojournal.core.upload.UploadState
import com.shamle.chemphotojournal.core.upload.UploadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadReducerTest {
    private val r = UploadReducer

    @Test fun happyPathTracksBytesAndPercent() {
        var s = r.reduce(UploadState(), UploadEvent.Start(totalBytes = 1000, at = 5))
        assertEquals(UploadStatus.UPLOADING, s.status)
        assertEquals(1, s.attempts)
        assertEquals(5L, s.startedAt)
        s = r.reduce(s, UploadEvent.SessionCreated("https://upload/session"))
        s = r.reduce(s, UploadEvent.Progress(450))
        assertEquals(45, s.percent)
        s = r.reduce(s, UploadEvent.Complete("file1", "https://drive/view", at = 9))
        assertEquals(UploadStatus.COMPLETED, s.status)
        assertEquals(100, s.percent)
        assertEquals(1000L, s.bytesUploaded)
        assertEquals("file1", s.driveFileId)
        assertNull(s.sessionUri)
        assertEquals(9L, s.completedAt)
    }

    @Test fun progressIsClampedToTotal() {
        val s = r.reduceAll(UploadState(), listOf(UploadEvent.Start(100, 0), UploadEvent.Progress(250)))
        assertEquals(100L, s.bytesUploaded)
        assertEquals(100, s.percent)
    }

    @Test fun lateEventsCannotResurrectCancelledOrCompleted() {
        val cancelled = r.reduceAll(UploadState(), listOf(UploadEvent.Start(100, 0), UploadEvent.Cancel))
        assertEquals(UploadStatus.CANCELLED, cancelled.status)
        assertEquals(cancelled, r.reduce(cancelled, UploadEvent.Progress(50)))
        assertEquals(cancelled, r.reduce(cancelled, UploadEvent.Complete("x", null, 1)))
        assertEquals(cancelled, r.reduce(cancelled, UploadEvent.Fail("boom")))

        val done = r.reduceAll(UploadState(), listOf(UploadEvent.Start(10, 0), UploadEvent.Complete("f", null, 1)))
        assertEquals(done, r.reduce(done, UploadEvent.Fail("late")))
        assertEquals(done, r.reduce(done, UploadEvent.Cancel))
        assertEquals(done, r.reduce(done, UploadEvent.Retry))
    }

    @Test fun queuedCanBeCancelledWithoutStarting() {
        val s = r.reduce(UploadState(), UploadEvent.Cancel)
        assertEquals(UploadStatus.CANCELLED, s.status)
        assertTrue(s.canRetry)
    }

    @Test fun failedRetryKeepsSessionAndResumes() {
        var s = r.reduceAll(
            UploadState(),
            listOf(UploadEvent.Start(1000, 0), UploadEvent.SessionCreated("sess"), UploadEvent.Progress(600), UploadEvent.Fail("Network lost")),
        )
        assertEquals(UploadStatus.FAILED, s.status)
        assertEquals("Network lost", s.error)
        assertTrue(s.canRetry)
        assertFalse(s.canCancel)
        s = r.reduce(s, UploadEvent.Retry)
        assertEquals(UploadStatus.QUEUED, s.status)
        assertNull(s.error)
        assertEquals("sess", s.sessionUri)
        s = r.reduce(s, UploadEvent.Start(1000, 50))
        assertEquals(600L, s.bytesUploaded)
        assertEquals("sess", s.sessionUri)
        assertEquals(0L, s.startedAt)
    }

    @Test fun changedFileSizeDropsSession() {
        val s = r.reduceAll(
            UploadState(),
            listOf(UploadEvent.Start(1000, 0), UploadEvent.SessionCreated("sess"), UploadEvent.Progress(600), UploadEvent.Fail("x"), UploadEvent.Retry, UploadEvent.Start(2000, 1)),
        )
        assertEquals(0L, s.bytesUploaded)
        assertNull(s.sessionUri)
    }

    @Test fun resetSessionStartsOver() {
        val s = r.reduceAll(UploadState(), listOf(UploadEvent.Start(1000, 0), UploadEvent.SessionCreated("s"), UploadEvent.Progress(500), UploadEvent.ResetSession))
        assertEquals(UploadStatus.UPLOADING, s.status)
        assertEquals(0L, s.bytesUploaded)
        assertNull(s.sessionUri)
    }

    @Test fun requeueOnlyFromUploading() {
        val up = r.reduce(UploadState(), UploadEvent.Start(10, 0))
        assertEquals(UploadStatus.QUEUED, r.reduce(up, UploadEvent.Requeue).status)
        val failed = r.reduce(up, UploadEvent.Fail("x"))
        assertEquals(UploadStatus.FAILED, r.reduce(failed, UploadEvent.Requeue).status)
    }

    @Test fun startIgnoredUnlessQueued() {
        val up = r.reduce(UploadState(), UploadEvent.Start(10, 0))
        assertEquals(up, r.reduce(up, UploadEvent.Start(10, 1)))
    }

    @Test fun parseUnknownStatusIsFailed() {
        assertEquals(UploadStatus.COMPLETED, UploadStatus.parse("COMPLETED"))
        assertEquals(UploadStatus.FAILED, UploadStatus.parse("nope"))
    }

    @Test fun resumableRangeParsing() {
        assertEquals(0L, ResumableProtocol.nextOffsetFromRange(null))
        assertEquals(0L, ResumableProtocol.nextOffsetFromRange(""))
        assertEquals(1048576L, ResumableProtocol.nextOffsetFromRange("bytes=0-1048575"))
        assertEquals(0L, ResumableProtocol.nextOffsetFromRange("garbage"))
    }

    @Test fun chunkSizesAreMultiplesOf256KiBExceptLast() {
        val total = 20_000_000L
        var offset = 0L
        val sizes = mutableListOf<Long>()
        while (offset < total) {
            val n = ResumableProtocol.chunkSize(offset, total)
            sizes += n
            offset += n
        }
        assertEquals(total, sizes.sum())
        sizes.dropLast(1).forEach { assertEquals(0L, it % ResumableProtocol.CHUNK_GRANULARITY) }
        assertEquals(8L * 1024 * 1024, sizes.first())
    }

    @Test fun contentRangeHeaders() {
        assertEquals("bytes 0-99/250", ResumableProtocol.contentRange(0, 100, 250))
        assertEquals("bytes 200-249/250", ResumableProtocol.contentRange(200, 50, 250))
        assertEquals("bytes */0", ResumableProtocol.contentRange(0, 0, 0))
        assertEquals("bytes */250", ResumableProtocol.statusQuery(250))
    }

    @Test fun retryClassification() {
        assertTrue(ResumableProtocol.isTransient(503))
        assertTrue(ResumableProtocol.isTransient(429))
        assertFalse(ResumableProtocol.isTransient(403))
        assertTrue(ResumableProtocol.isSessionExpired(410))
        assertEquals(32_000L, ResumableProtocol.backoffMillis(9))
        assertEquals(2_000L, ResumableProtocol.backoffMillis(1))
    }

    @Test fun driveNamesKeepExtensionAndNeverEmpty() {
        assertEquals("ABC-CW7_2026-10-07_143205_01.jpg", UploadNames.forDrive("", "ABC-CW7_2026-10-07_143205_01.jpg"))
        assertEquals("best_shot.jpg", UploadNames.forDrive("best shot", "X_01.jpg"))
        assertEquals("best_shot.png", UploadNames.forDrive("best shot.png", "X_01.jpg"))
        assertEquals("a_b.jpg", UploadNames.forDrive("a/b", "X_01.jpg"))
        assertEquals("X_01.jpg", UploadNames.forDrive("   ", "X_01.jpg"))
    }

    @Test fun notificationWording() {
        assertEquals("Uploading 3 of 12 · 45%", UploadMessages.progress(3, 12, 45))
        assertEquals("12 photos uploaded to Chemistry Photo Journal / Adhesives", UploadMessages.completed(12, "Adhesives"))
        assertEquals("1 photo uploaded to Chemistry Photo Journal / P", UploadMessages.completed(1, "P"))
        assertEquals("2 of 5 uploads failed", UploadMessages.failed(2, 5))
        assertEquals("4.0 MB", UploadMessages.bytes(4L * 1024 * 1024))
    }
}
