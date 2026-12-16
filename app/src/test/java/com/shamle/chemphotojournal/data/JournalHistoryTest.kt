package com.shamle.chemphotojournal.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shamle.chemphotojournal.core.history.JsonDiff
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.db.TargetType
import com.shamle.chemphotojournal.data.repo.AuditAction
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.History
import com.shamle.chemphotojournal.data.repo.JournalRepository
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.RecycleRepository
import com.shamle.chemphotojournal.data.repo.RestoreResult
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.data.repo.VersionRepository
import com.shamle.chemphotojournal.data.repo.createProjectWithDefaults
import com.shamle.chemphotojournal.data.repo.isEdited
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class JournalHistoryTest {
    private lateinit var db: AppDatabase
    private lateinit var history: History
    private lateinit var fields: FieldRepository
    private lateinit var compounds: CompoundRepository
    private lateinit var sessions: SessionRepository
    private lateinit var photos: PhotoRepository
    private lateinit var journal: JournalRepository
    private lateinit var versions: VersionRepository
    private lateinit var recycle: RecycleRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        history = History(db)
        fields = FieldRepository(db, history)
        compounds = CompoundRepository(db, history)
        sessions = SessionRepository(db, fields, history)
        photos = PhotoRepository(db, sessions, fields, history)
        journal = JournalRepository(db, history)
        versions = VersionRepository(db, history)
        recycle = RecycleRepository(db, history, photos, compounds, journal)
    }

    @After fun tearDown() = db.close()

    private val zone = ZoneId.systemDefault()
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        LocalDate.of(y, m, d).atTime(h, min).atZone(zone).toInstant().toEpochMilli()

    private suspend fun pick(projectId: Long, key: String, label: String): FieldValue {
        val f = fields.listFields(projectId).first { it.key == key }
        return FieldValue(f.id, listOf(f.options.first { it.label == label }.id))
    }

    private suspend fun setup(): Triple<Long, Long, Long> {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val cid = compounds.create(pid, "", "ADASDA", null)
        val sid = sessions.start(
            pid,
            SessionDraft(
                compoundId = cid, batch = "B1",
                values = listOf(pick(pid, "direction", "Clockwise"), pick(pid, "rpm", "7000")),
                sharedNote = "Fresh solvent", applyNoteToPhotos = true, codeOverride = null,
            ),
        )
        return Triple(pid, cid, sid)
    }

    @Test fun manualEntryCanBeAddedEditedAndBackdatedWithAudit() = runTest {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val t1 = at(2026, 10, 1, 9, 30)
        val id = journal.addManual(pid, "", "Cleaned rotor\nfound residue", t1)

        val created = db.journalEntries().get(id)!!
        assertTrue(created.isManual)
        assertEquals("Cleaned rotor", created.summary)
        assertEquals(t1, created.occurredAt)
        assertFalse(created.isEdited)
        val day1 = journal.observeDay(pid, LocalDate.of(2026, 10, 1)).first()
        assertEquals(listOf(id), day1.filter { it.isManual }.map { it.id })

        // Back-date to another day and give it a title.
        val t2 = at(2026, 9, 28, 16, 5)
        assertTrue(journal.updateManual(id, "Rotor service", "Cleaned rotor", t2))
        val edited = db.journalEntries().get(id)!!
        assertEquals("Rotor service", edited.summary)
        assertEquals(t2, edited.occurredAt)
        assertTrue(edited.isEdited)
        assertTrue(journal.observeDay(pid, LocalDate.of(2026, 10, 1)).first().none { it.isManual })
        assertEquals(listOf(id), journal.observeDay(pid, LocalDate.of(2026, 9, 28)).first().filter { it.isManual }.map { it.id })

        val audit = db.audit().listFor(TargetType.JOURNAL, id)
        assertEquals(listOf(AuditAction.CREATE, AuditAction.UPDATE), audit.map { it.action })
        assertNull(audit[0].beforeJson)
        val changed = JsonDiff.diff(audit[1].beforeJson, audit[1].afterJson, setOf("updatedAt")).map { it.path }
        assertTrue("summary" in changed && "occurredAt" in changed)

        // Nothing changed: no new version.
        assertFalse(journal.updateManual(id, "Rotor service", "Cleaned rotor", t2))
        assertEquals(2, db.audit().listFor(TargetType.JOURNAL, id).size)

        // Soft delete, then undo.
        journal.softDelete(id)
        assertTrue(journal.observeDay(pid, LocalDate.of(2026, 9, 28)).first().none { it.isManual })
        journal.restore(id)
        assertEquals(1, journal.observeDay(pid, LocalDate.of(2026, 9, 28)).first().count { it.isManual })
        assertEquals(
            listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.DELETE, AuditAction.RESTORE),
            db.audit().listFor(TargetType.JOURNAL, id).map { it.action },
        )
    }

    @Test fun automaticEntriesCannotBeEditedAsManual() = runTest {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val auto = db.journal().observeRange(pid, 0, Long.MAX_VALUE).first().first()
        assertFalse(auto.isManual)
        assertFalse(journal.updateManual(auto.id, "x", "y", auto.occurredAt))
    }

    @Test fun dayStatsCountPhotosAndCompounds() = runTest {
        val (pid, _, sid) = setup()
        val t = at(2026, 10, 7, 10, 0)
        photos.addCaptured(sid, "content://test/1", "a.jpg", t, null, null)
        photos.addCaptured(sid, "content://test/2", "b.jpg", t + 60_000, null, null)
        val stats = journal.observeDayStats(pid, LocalDate.of(2026, 10, 7)).first()
        assertEquals(2, stats.photos)
        assertEquals(1, stats.compounds)
        assertEquals(0, journal.observeDayStats(pid, LocalDate.of(2026, 10, 8)).first().photos)
    }

    @Test fun compoundCanBeRestoredFromHistoryAndHistoryIsKept() = runTest {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val cid = compounds.create(pid, "Name1", "CODE1", "n1")
        compounds.update(compounds.get(cid)!!.copy(displayName = "Name2", code = "CODE2", notes = "n2"))
        val events = db.audit().listFor(TargetType.COMPOUND, cid)
        assertEquals(listOf(AuditAction.CREATE, AuditAction.UPDATE), events.map { it.action })

        assertEquals(RestoreResult.Done, versions.restore(events[0], useBefore = false))
        val back = compounds.get(cid)!!
        assertEquals("CODE1", back.code)
        assertEquals("Name1", back.displayName)
        assertEquals("n1", back.notes)

        val after = db.audit().listFor(TargetType.COMPOUND, cid)
        assertEquals(listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.RESTORE_VERSION), after.map { it.action })
        assertTrue(after.last().beforeJson!!.contains("CODE2"))
        assertTrue(after.last().afterJson!!.contains("CODE1"))

        // The state is already what the UPDATE event started from, so undoing it changes nothing.
        assertEquals(RestoreResult.NoChange, versions.restore(events[1], useBefore = true))
        assertEquals(3, db.audit().listFor(TargetType.COMPOUND, cid).size)

        assertEquals(RestoreResult.Done, versions.restore(events[1], useBefore = false))
        assertEquals("CODE2", compounds.get(cid)!!.code)
    }

    @Test fun restoringKeepsDeletionState() = runTest {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val cid = compounds.create(pid, "A", "A1", null)
        compounds.update(compounds.get(cid)!!.copy(displayName = "B", code = "B1"))
        compounds.softDelete(cid)
        val create = db.audit().listFor(TargetType.COMPOUND, cid).first()
        assertEquals(RestoreResult.Done, versions.restore(create, useBefore = false))
        assertNotNull(compounds.get(cid)!!.deletedAt)
        assertEquals("A1", compounds.get(cid)!!.code)
    }

    @Test fun photoCanBeRestoredFromHistory() = runTest {
        val (pid, _, sid) = setup()
        val p = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        val originalValues = db.photos().values(p).map { it.fieldId to it.optionId }.toSet()
        val aw = pick(pid, "direction", "Anticlockwise")
        photos.applyPatch(
            listOf(p),
            MetadataPatch(fieldOps = listOf(FieldOp.Set(aw)), note = MetadataPatch.NoteChange.Replace("changed")),
        )
        assertEquals("changed", db.photos().get(p)!!.note)
        val events = db.audit().listFor(TargetType.PHOTO, p)
        assertEquals(listOf(AuditAction.CREATE, AuditAction.UPDATE), events.map { it.action })

        assertEquals(RestoreResult.Done, versions.restore(events[1], useBefore = true))
        assertEquals("Fresh solvent", db.photos().get(p)!!.note)
        assertEquals(originalValues, db.photos().values(p).map { it.fieldId to it.optionId }.toSet())
        assertEquals(
            listOf(AuditAction.CREATE, AuditAction.UPDATE, AuditAction.RESTORE_VERSION),
            db.audit().listFor(TargetType.PHOTO, p).map { it.action },
        )
        // The bare creation snapshot is restorable too (it carries no field values, so they stay).
        assertEquals(RestoreResult.NoChange, versions.restore(events[0], useBefore = false))
        // Identity never changes.
        assertEquals("content://test/1", db.photos().get(p)!!.mediaStoreUri)

        // Plain-text events (favorite=...) cannot be restored.
        photos.setFavorite(p, true)
        val fav = db.audit().listFor(TargetType.PHOTO, p).last()
        assertFalse(VersionRepository.canRestore(fav))
    }

    @Test fun recycleBinRestoresAndPurgesRows() = runTest {
        val (pid, cid, sid) = setup()
        val p1 = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        val p2 = photos.addCaptured(sid, "content://test/2", "b.jpg", 2000, null, null)
        val entry = journal.addManual(pid, "Note", "text", at(2026, 10, 1, 8, 0))

        photos.softDelete(p1)
        compounds.softDelete(cid)
        journal.softDelete(entry)
        val bin = recycle.observe(pid).first()
        assertEquals(listOf(p1), bin.photos.map { it.id })
        assertEquals(listOf(cid), bin.compounds.map { it.id })
        assertEquals(listOf(entry), bin.journal.map { it.id })
        assertEquals(3, bin.total)

        recycle.restorePhoto(p1)
        recycle.restoreCompound(cid)
        recycle.restoreJournal(entry)
        assertEquals(0, recycle.observe(pid).first().total)
        assertNull(db.photos().get(p1)!!.deletedAt)

        // Permanent deletion removes rows (and cascades values) but keeps the audit trail.
        photos.softDelete(p1)
        recycle.purgePhotos(listOf(p1, p2)) // p2 is not in the bin and must survive
        assertNull(db.photos().get(p1))
        assertTrue(db.photos().values(p1).isEmpty())
        assertNotNull(db.photos().get(p2))
        assertEquals(AuditAction.PURGE, db.audit().listFor(TargetType.PHOTO, p1).last().action)
        assertNotNull(db.audit().listFor(TargetType.PHOTO, p1).last().beforeJson)

        compounds.softDelete(cid)
        recycle.purgeCompound(cid)
        assertNull(db.compounds().get(cid))
        assertNull(db.photos().get(p2)!!.compoundId)
        assertTrue(db.photos().get(p2)!!.generatedCode.startsWith("ADASDA-CW7"))

        journal.softDelete(entry)
        recycle.purgeJournal(entry)
        assertNull(db.journalEntries().get(entry))
    }

    @Test fun sessionsCanBeRestoredAndPurgedFromTheBin() = runTest {
        val (pid, _, sid) = setup()
        val p = photos.addCaptured(sid, "content://test/1", "a.jpg", 1000, null, null)
        val s = db.sessions().get(sid)!!
        db.sessions().update(s.copy(deletedAt = 5L))
        assertEquals(listOf(sid), recycle.observe(pid).first().sessions.map { it.id })

        recycle.restoreSession(sid)
        assertNull(db.sessions().get(sid)!!.deletedAt)
        assertEquals(AuditAction.RESTORE, db.audit().listFor(TargetType.SESSION, sid).last().action)

        recycle.purgeSession(sid) // not deleted: ignored
        assertNotNull(db.sessions().get(sid))

        db.sessions().update(db.sessions().get(sid)!!.copy(deletedAt = 6L))
        recycle.purgeSession(sid)
        assertNull(db.sessions().get(sid))
        assertNull(db.photos().get(p)!!.sessionId)
    }
}
