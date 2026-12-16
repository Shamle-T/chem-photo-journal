package com.shamle.chemphotojournal.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.DefaultsChangeScope
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.repo.AuditAction
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.History
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.data.repo.createProjectWithDefaults
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Milestone 2: moving photos, editing session defaults after capture, code regeneration, session recycle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CaptureRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var history: History
    private lateinit var fields: FieldRepository
    private lateinit var compounds: CompoundRepository
    private lateinit var sessions: SessionRepository
    private lateinit var photos: PhotoRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        history = History(db)
        fields = FieldRepository(db, history)
        compounds = CompoundRepository(db, history)
        sessions = SessionRepository(db, fields, history)
        photos = PhotoRepository(db, sessions, fields, history)
    }

    @After fun tearDown() = db.close()

    private suspend fun pick(projectId: Long, key: String, label: String): FieldValue {
        val f = fields.listFields(projectId).first { it.key == key }
        return FieldValue(f.id, listOf(f.options.first { it.label == label }.id))
    }

    private suspend fun draft(pid: Long, cid: Long?, direction: String = "Clockwise", batch: String = "B1") = SessionDraft(
        compoundId = cid, batch = batch,
        values = listOf(
            pick(pid, "direction", direction), pick(pid, "rpm", "7000"), pick(pid, "position", "North"),
            pick(pid, "time", "20 min"), pick(pid, "mode", "Confined"),
        ),
        sharedNote = null, applyNoteToPhotos = false, codeOverride = null,
    )

    private suspend fun project(): Pair<Long, Long> {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        return pid to compounds.create(pid, "", "ADASDA", null)
    }

    private suspend fun add(sid: Long, n: Int) = photos.addCaptured(sid, "content://test/$sid/$n", "$n.jpg", n * 1000L, null, null)

    @Test fun moveToSessionAndUndo() = runTest {
        val (pid, cid) = project()
        val s1 = sessions.start(pid, draft(pid, cid))
        val s2 = sessions.start(pid, draft(pid, cid, direction = "Anticlockwise"))
        val p1 = add(s1, 1)
        val p2 = add(s1, 2)

        val previous = photos.moveToSession(listOf(p1), s2)
        assertEquals(mapOf(p1 to s1), previous)
        assertEquals(listOf(p2), photos.observeForSession(s1).first().map { it.id })
        assertEquals(listOf(p1), photos.observeForSession(s2).first().map { it.id })
        // Only the link changes: the photo keeps its own (clockwise) metadata and code.
        assertEquals("ADASDA-CW7-NV1", db.photos().get(p1)!!.generatedCode)
        assertEquals(AuditAction.UPDATE, db.audit().listFor(TargetType.PHOTO, p1).last().action)

        photos.restoreSessions(previous)
        assertEquals(setOf(p1, p2), photos.observeForSession(s1).first().map { it.id }.toSet())
    }

    @Test fun editingSessionDefaultsPropagatesAndKeepsOverrides() = runTest {
        val (pid, cid) = project()
        val sid = sessions.start(pid, draft(pid, cid))
        val p1 = add(sid, 1)
        val p2 = add(sid, 2)
        val p3 = add(sid, 3)
        // p1's batch was corrected by hand: it must survive the session edit.
        photos.applyPatch(listOf(p1), MetadataPatch(batch = MetadataPatch.Change("B9")))

        val result = sessions.updateDefaults(sid, draft(pid, cid, direction = "Anticlockwise", batch = "B2"), DefaultsChangeScope.EXISTING_AND_FUTURE)

        assertEquals(3, result.updatedPhotos)
        assertEquals(1, result.skippedPhotos)
        assertEquals("ADASDA-AW7-NV1", db.sessions().get(sid)!!.generatedCode)
        val aw = pick(pid, "direction", "Anticlockwise").optionIds.single()
        for (id in listOf(p1, p2, p3)) {
            assertTrue(db.photos().values(id).any { it.optionId == aw })
            assertEquals("ADASDA-AW7-NV1", db.photos().get(id)!!.generatedCode)
        }
        assertEquals("B9", db.photos().get(p1)!!.batchNumber)
        assertEquals("B2", db.photos().get(p2)!!.batchNumber)
        // New photos use the new defaults.
        val p4 = add(sid, 4)
        assertEquals("B2", db.photos().get(p4)!!.batchNumber)
        assertEquals("ADASDA-AW7-NV1", db.photos().get(p4)!!.generatedCode)
    }

    @Test fun futureOnlyLeavesExistingPhotos() = runTest {
        val (pid, cid) = project()
        val sid = sessions.start(pid, draft(pid, cid))
        val p1 = add(sid, 1)
        val result = sessions.updateDefaults(sid, draft(pid, cid, direction = "Anticlockwise"), DefaultsChangeScope.FUTURE_ONLY)
        assertEquals(0, result.updatedPhotos)
        assertEquals("ADASDA-CW7-NV1", db.photos().get(p1)!!.generatedCode)
        assertEquals("ADASDA-AW7-NV1", db.photos().get(add(sid, 2))!!.generatedCode)
    }

    @Test fun photoEditRegeneratesCodeButOverrideWins() = runTest {
        val (pid, cid) = project()
        val sid = sessions.start(pid, draft(pid, cid))
        val p1 = add(sid, 1)
        val aw = pick(pid, "direction", "Anticlockwise")

        val previous = photos.applyPatch(listOf(p1), MetadataPatch(fieldOps = listOf(FieldOp.Set(aw))))
        assertEquals("ADASDA-AW7-NV1", db.photos().get(p1)!!.generatedCode)
        photos.restoreMetadata(previous)
        assertEquals("ADASDA-CW7-NV1", db.photos().get(p1)!!.generatedCode)

        photos.applyPatch(listOf(p1), MetadataPatch(codeOverride = MetadataPatch.Change("MANUAL-1")))
        photos.applyPatch(listOf(p1), MetadataPatch(compoundId = MetadataPatch.Change(null)))
        val p = db.photos().get(p1)!!
        assertEquals("MANUAL-1", p.codeOverride)
        assertEquals("CW7-NV1", p.generatedCode)

        // A note-only edit leaves the code alone.
        photos.applyPatch(listOf(p1), MetadataPatch(note = MetadataPatch.NoteChange.Replace("hello")))
        assertEquals("CW7-NV1", db.photos().get(p1)!!.generatedCode)
    }

    @Test fun sessionSoftDeleteAndRestoreBringsBackItsPhotosOnly() = runTest {
        val (pid, cid) = project()
        val sid = sessions.start(pid, draft(pid, cid))
        val p1 = add(sid, 1)
        val p2 = add(sid, 2)
        photos.softDelete(p2) // deleted earlier on its own
        sessions.softDelete(sid)
        assertNotNull(db.sessions().get(sid)!!.deletedAt)
        assertTrue(sessions.observeSummaries(pid).first().none { it.session.id == sid })
        assertTrue(photos.observeForSession(sid).first().isEmpty())

        sessions.restore(sid)
        assertNull(db.sessions().get(sid)!!.deletedAt)
        assertEquals(listOf(p1), photos.observeForSession(sid).first().map { it.id })
    }

    @Test fun bulkDeleteAndRestore() = runTest {
        val (pid, cid) = project()
        val sid = sessions.start(pid, draft(pid, cid))
        val ids = listOf(add(sid, 1), add(sid, 2))
        assertEquals(ids.toSet(), photos.softDeleteAll(ids).toSet())
        assertTrue(photos.observeForSession(sid).first().isEmpty())
        photos.restoreAll(ids)
        assertEquals(2, photos.observeForSession(sid).first().size)
    }
}
