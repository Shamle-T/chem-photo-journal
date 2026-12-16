package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.Fixtures.field
import com.shamle.chemphotojournal.core.Fixtures.opt
import com.shamle.chemphotojournal.core.Fixtures.pick
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.DefaultsChangeScope
import com.shamle.chemphotojournal.core.session.DefaultsPropagation
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataEditor
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.core.session.SessionDefaults
import com.shamle.chemphotojournal.core.session.Snapshots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataTest {

    private val defaults = SessionDefaults(
        compoundId = 1, batch = "B1",
        values = listOf(pick("direction", "Clockwise"), pick("rpm", "7000"), pick("state", "Reaction start")),
        sharedNote = "Fresh solvent", applyNoteToPhotos = true,
        generatedCode = "ADA-CW7", codeOverride = null,
    )

    @Test fun `new photo receives a snapshot of session defaults`() {
        val p = Snapshots.forNewPhoto(defaults)
        assertEquals(1L, p.compoundId)
        assertEquals("B1", p.batch)
        assertEquals("Fresh solvent", p.note)
        assertEquals("ADA-CW7", p.effectiveCode)
        assertEquals(defaults.values, p.values)
    }

    @Test fun `shared note is not copied when disabled`() =
        assertNull(Snapshots.forNewPhoto(defaults.copy(applyNoteToPhotos = false)).note)

    @Test fun `overriding one photo does not touch another`() {
        val a = Snapshots.forNewPhoto(defaults)
        val b = Snapshots.forNewPhoto(defaults)
        val a2 = MetadataEditor.apply(a, MetadataPatch(fieldOps = listOf(FieldOp.Set(pick("direction", "Anticlockwise")))))
        assertEquals(pick("direction", "Anticlockwise"), a2.value(field("direction").id))
        assertEquals(pick("direction", "Clockwise"), b.value(field("direction").id))
    }

    @Test fun `bulk add tag keeps existing tags and unrelated fields`() {
        val photos = mapOf(
            1L to Snapshots.forNewPhoto(defaults),
            2L to MetadataEditor.apply(Snapshots.forNewPhoto(defaults),
                MetadataPatch(fieldOps = listOf(FieldOp.Set(pick("state", "Transferred"))), batch = MetadataPatch.Change("B9"))),
        )
        val stateId = field("state").id
        val out = MetadataEditor.applyAll(photos, MetadataPatch(fieldOps = listOf(FieldOp.AddOptions(stateId, setOf(opt("state", "Recrystallized").id)))))
        assertEquals(setOf(opt("state", "Reaction start").id, opt("state", "Recrystallized").id), out[1]!!.value(stateId)!!.optionIds.toSet())
        assertEquals(setOf(opt("state", "Transferred").id, opt("state", "Recrystallized").id), out[2]!!.value(stateId)!!.optionIds.toSet())
        assertEquals("B9", out[2]!!.batch)
        assertEquals(pick("rpm", "7000"), out[2]!!.value(field("rpm").id))
    }

    @Test fun `bulk remove tag and append note`() {
        val stateId = field("state").id
        val p = MetadataEditor.apply(Snapshots.forNewPhoto(defaults), MetadataPatch(
            fieldOps = listOf(FieldOp.RemoveOptions(stateId, setOf(opt("state", "Reaction start").id))),
            note = MetadataPatch.NoteChange.Append("Colour change"),
        ))
        assertNull(p.value(stateId))
        assertEquals("Fresh solvent\nColour change", p.note)
    }

    @Test fun `patch can clear compound and batch`() {
        val p = MetadataEditor.apply(Snapshots.forNewPhoto(defaults),
            MetadataPatch(compoundId = MetadataPatch.Change(null), batch = MetadataPatch.Change(" ")))
        assertNull(p.compoundId)
        assertNull(p.batch)
    }

    @Test fun `future-only change leaves existing photos alone`() {
        val photos = mapOf(1L to Snapshots.forNewPhoto(defaults))
        val r = DefaultsPropagation.propagate(defaults, defaults.copy(batch = "B2"), photos, DefaultsChangeScope.FUTURE_ONLY)
        assertTrue(r.updated.isEmpty())
    }

    @Test fun `propagation updates inherited values but keeps per-photo overrides`() {
        val dirId = field("direction").id
        val inherited = Snapshots.forNewPhoto(defaults)
        val overridden = MetadataEditor.apply(inherited, MetadataPatch(fieldOps = listOf(FieldOp.Set(pick("direction", "Anticlockwise")))))
        val newDefaults = defaults.copy(
            values = defaults.values.map { if (it.fieldId == dirId) pick("direction", "Anticlockwise").copy() else it }
                .map { if (it.fieldId == field("rpm").id) pick("rpm", "5000") else it },
        )
        val r = DefaultsPropagation.propagate(defaults, newDefaults, mapOf(1L to inherited, 2L to overridden), DefaultsChangeScope.EXISTING_AND_FUTURE)
        assertEquals(pick("rpm", "5000"), r.updated[1]!!.value(field("rpm").id))
        assertEquals(pick("direction", "Anticlockwise"), r.updated[1]!!.value(dirId))
        // photo 2 already had Anticlockwise (its own override) -> no direction skip, but rpm updated
        assertEquals(pick("rpm", "5000"), r.updated[2]!!.value(field("rpm").id))
    }

    @Test fun `propagation reports skipped overrides`() {
        val inherited = Snapshots.forNewPhoto(defaults)
        val ownBatch = inherited.copy(batch = "B7")
        val r = DefaultsPropagation.propagate(defaults, defaults.copy(batch = "B2"), mapOf(1L to inherited, 2L to ownBatch), DefaultsChangeScope.EXISTING_AND_FUTURE)
        assertEquals("B2", r.updated[1]!!.batch)
        assertTrue(2L !in r.updated)
        assertEquals(listOf("batch"), r.skippedOverrides[2])
    }

    @Test fun `value equality ignores pick order`() {
        assertTrue(FieldValue(1, listOf(1, 2)).sameAs(FieldValue(1, listOf(2, 1))))
    }
}
