package com.shamle.chemphotojournal.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.repo.AuditAction
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.History
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.SearchRepository
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.data.repo.createProjectWithDefaults
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RepositoryTest {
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

    private suspend fun setup(): Triple<Long, Long, Long> {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val cid = compounds.create(pid, "", "ADASDA", null)
        val sid = sessions.start(pid, SessionDraft(
            compoundId = cid, batch = "B1",
            values = listOf(
                pick(pid, "direction", "Clockwise"), pick(pid, "rpm", "7000"), pick(pid, "position", "North"),
                pick(pid, "time", "20 min"), pick(pid, "mode", "Confined"),
            ),
            sharedNote = "Fresh solvent", applyNoteToPhotos = true, codeOverride = null,
        ))
        return Triple(pid, cid, sid)
    }

    @Test fun seedsEditableDefaultsWithConfirmedCodesOnly() = runTest {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val list = fields.listFields(pid)
        assertEquals("7", list.first { it.key == "rpm" }.options.first { it.label == "7000" }.code)
        assertEquals(null, list.first { it.key == "rpm" }.options.first { it.label == "5000" }.code)
        assertTrue(list.any { it.key == "components" })
    }

    @Test fun sessionGeneratesCodeAndPhotosInheritSnapshot() = runTest {
        val (pid, cid, sid) = setup()
        assertEquals("ADASDA-CW7-NV1", db.sessions().get(sid)!!.generatedCode)
        val p1 = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, 4000, 3000)
        val p2 = photos.addCaptured(sid, "content://test/2", "b.jpg", 2000, 4000, 3000)
        for (id in listOf(p1, p2)) {
            val p = db.photos().get(id)!!
            assertEquals(cid, p.compoundId)
            assertEquals("B1", p.batchNumber)
            assertEquals("Fresh solvent", p.note)
            assertEquals("ADASDA-CW7-NV1", p.generatedCode)
            assertEquals(5, db.photos().values(id).size)
            assertEquals(AuditAction.CREATE, db.audit().listFor(TargetType.PHOTO, id).single().action)
        }
        assertEquals(pid, db.photos().get(p1)!!.projectId)
    }

    @Test fun editingOnePhotoLeavesOthersAndUndoRestores() = runTest {
        val (pid, _, sid) = setup()
        val p1 = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        val p2 = photos.addCaptured(sid, "content://test/2", "b.jpg", 2000, null, null)
        val aw = pick(pid, "direction", "Anticlockwise")
        val previous = photos.applyPatch(listOf(p1), MetadataPatch(fieldOps = listOf(FieldOp.Set(aw))))
        assertTrue(db.photos().values(p1).any { it.optionId == aw.optionIds.single() })
        assertTrue(db.photos().values(p2).none { it.optionId == aw.optionIds.single() })
        assertEquals(listOf(AuditAction.CREATE, AuditAction.UPDATE), db.audit().listFor(TargetType.PHOTO, p1).map { it.action })
        assertNotNull(db.audit().listFor(TargetType.PHOTO, p1).last().beforeJson)

        photos.restoreMetadata(previous)
        assertTrue(db.photos().values(p1).none { it.optionId == aw.optionIds.single() })
    }

    @Test fun bulkTagAddKeepsUnrelatedMetadata() = runTest {
        val (pid, _, sid) = setup()
        val ids = listOf(
            photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null),
            photos.addCaptured(sid, "content://test/2", "b.jpg", 2000, null, null),
        )
        val state = fields.listFields(pid).first { it.key == "state" }
        val recryst = state.options.first { it.label == "Recrystallized" }.id
        photos.applyPatch(ids, MetadataPatch(fieldOps = listOf(FieldOp.AddOptions(state.id, setOf(recryst)))))
        for (id in ids) {
            val rows = db.photos().values(id)
            assertEquals(6, rows.size)
            assertEquals("B1", db.photos().get(id)!!.batchNumber)
        }
    }

    @Test fun recycleBinHidesAndRestores() = runTest {
        val (_, _, sid) = setup()
        val p1 = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        photos.softDelete(p1)
        assertTrue(photos.observeForSession(sid).first().isEmpty())
        assertNotNull(db.photos().get(p1)) // still stored
        photos.restore(p1)
        assertEquals(listOf(p1), photos.observeForSession(sid).first().map { it.id })
    }

    @Test fun finishingSessionWritesDailyLogSummary() = runTest {
        val (pid, _, sid) = setup()
        photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        photos.addCaptured(sid, "content://test/2", "b.jpg", 2000, null, null)
        sessions.finish(sid)
        val log = db.journal().observeRange(pid, 0, Long.MAX_VALUE).first()
        val entry = log.last()
        assertEquals("ADASDA-CW7-NV1 — 2 photos captured", entry.summary)
        assertTrue(entry.body!!.contains("Clockwise"))
        assertTrue(entry.body!!.contains("7000 RPM"))
    }

    @Test fun searchFindsByParameterCodeAndNote() = runTest {
        val (pid, _, sid) = setup()
        val p1 = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        val search = SearchRepository(db, fields)
        suspend fun ids(q: String) = search.search(pid, flowOf(q), flowOf(SearchFilters())).first().map { it.photo.id }
        assertEquals(listOf(p1), ids("confined"))
        assertEquals(listOf(p1), ids("7000 RPM"))
        assertEquals(listOf(p1), ids("ADASDA"))
        assertEquals(listOf(p1), ids("fresh solvent"))
        assertEquals(emptyList<Long>(), ids("failed"))
    }
}
