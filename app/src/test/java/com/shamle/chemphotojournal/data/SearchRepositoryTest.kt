package com.shamle.chemphotojournal.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.search.SearchFilters
import com.shamle.chemphotojournal.data.db.AppDatabase
import com.shamle.chemphotojournal.data.repo.FieldRepository
import com.shamle.chemphotojournal.data.repo.History
import com.shamle.chemphotojournal.data.repo.PhotoRepository
import com.shamle.chemphotojournal.data.repo.SearchRepository
import com.shamle.chemphotojournal.data.repo.SessionDraft
import com.shamle.chemphotojournal.data.repo.SessionRepository
import com.shamle.chemphotojournal.data.repo.CompoundRepository
import com.shamle.chemphotojournal.data.repo.createProjectWithDefaults
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SearchRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var history: History
    private lateinit var fields: FieldRepository
    private lateinit var sessions: SessionRepository
    private lateinit var photos: PhotoRepository
    private lateinit var search: SearchRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        history = History(db)
        fields = FieldRepository(db, history)
        sessions = SessionRepository(db, fields, history)
        photos = PhotoRepository(db, sessions, fields, history)
        search = SearchRepository(db, fields)
    }

    @After fun tearDown() = db.close()

    private suspend fun pick(projectId: Long, key: String, label: String): FieldValue {
        val f = fields.listFields(projectId).first { it.key == key }
        return FieldValue(f.id, listOf(f.options.first { it.label == label }.id))
    }

    private data class Seed(val pid: Long, val optionClockwise: Long, val b1: List<Long>, val b2: List<Long>)

    private suspend fun seed(): Seed {
        val pid = createProjectWithDefaults(db, history, "Test", null)
        val cid = CompoundRepository(db, history).create(pid, "", "ADASDA", null)
        suspend fun session(batch: String, direction: String) = sessions.start(pid, SessionDraft(
            compoundId = cid, batch = batch, values = listOf(pick(pid, "direction", direction), pick(pid, "rpm", "7000")),
            sharedNote = null, applyNoteToPhotos = false, codeOverride = null,
        ))
        val s1 = session("B1", "Clockwise")
        val s2 = session("B2", "Anticlockwise")
        val b1 = listOf(photos.addCaptured(s1, "content://t/1", "a.jpg", 1000, null, null), photos.addCaptured(s1, "content://t/2", "b.jpg", 2000, null, null))
        val b2 = listOf(photos.addCaptured(s2, "content://t/3", "c.jpg", 3000, null, null))
        return Seed(pid, pick(pid, "direction", "Clockwise").optionIds.single(), b1, b2)
    }

    private suspend fun run(pid: Long, q: String, f: SearchFilters) =
        search.query(search.observeIndex(pid).first(), q, f).map { it.photo.id }.toSet()

    @Test fun favoritesAndBatchFilters() = runTest {
        val s = seed()
        photos.setFavorite(s.b1[0], true)
        photos.setFavorite(s.b2[0], true)
        assertEquals((s.b1 + s.b2).toSet(), run(s.pid, "", SearchFilters()))
        assertEquals(setOf(s.b1[0], s.b2[0]), run(s.pid, "", SearchFilters(favoritesOnly = true)))
        assertEquals(s.b2.toSet(), run(s.pid, "", SearchFilters(batch = "b2")))
        assertEquals(setOf(s.b1[0]), run(s.pid, "", SearchFilters(batch = "B1", favoritesOnly = true)))
        assertEquals(setOf(s.b1[0]), run(s.pid, "ADASDA", SearchFilters(batch = "B1", favoritesOnly = true)))
    }

    @Test fun optionFilterAndUnfavoriteUpdatesIndex() = runTest {
        val s = seed()
        assertEquals(s.b1.toSet(), run(s.pid, "", SearchFilters(requiredOptionIds = setOf(s.optionClockwise))))
        photos.setFavorite(s.b1[1], true)
        assertEquals(setOf(s.b1[1]), run(s.pid, "", SearchFilters(favoritesOnly = true)))
        photos.setFavorite(s.b1[1], false)
        assertEquals(emptySet<Long>(), run(s.pid, "", SearchFilters(favoritesOnly = true)))
    }

    @Test fun searchFlowStillWorks() = runTest {
        val s = seed()
        val ids = search.search(s.pid, kotlinx.coroutines.flow.flowOf("anticlockwise"), kotlinx.coroutines.flow.flowOf(SearchFilters())).first().map { it.photo.id }
        assertEquals(s.b2, ids)
    }
}
