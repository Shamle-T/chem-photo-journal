package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.camera.ZoomSteps
import com.shamle.chemphotojournal.core.model.FieldValue
import com.shamle.chemphotojournal.core.session.FieldOp
import com.shamle.chemphotojournal.core.session.MetadataEditor
import com.shamle.chemphotojournal.core.session.MetadataPatch
import com.shamle.chemphotojournal.core.session.PhotoEdits
import com.shamle.chemphotojournal.core.session.PhotoMetadata
import com.shamle.chemphotojournal.core.session.PropagationResult
import com.shamle.chemphotojournal.core.session.changedFieldIds
import com.shamle.chemphotojournal.core.session.skippedPhotoCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureLogicTest {

    @Test fun `zoom steps respect lens range`() {
        assertEquals(listOf(1f, 2f, 3f, 5f), ZoomSteps.forRange(1f, 8f))
        assertEquals(listOf(0.6f, 1f, 5f, 10f), ZoomSteps.forRange(0.6f, 10f))
        assertEquals(listOf(1f), ZoomSteps.forRange(1f, 1f))
        assertTrue(ZoomSteps.forRange(0f, 0f).isEmpty())
    }

    @Test fun `zoom labels are compact`() {
        assertEquals("1×", ZoomSteps.label(1f))
        assertEquals("0.6×", ZoomSteps.label(0.6f))
        assertEquals("2.5×", ZoomSteps.label(2.5f))
        assertEquals(2f, ZoomSteps.selected(listOf(1f, 2f), 2.02f))
        assertNull(ZoomSteps.selected(listOf(1f, 2f), 1.5f))
    }

    @Test fun `changed fields ignore option order and empty values`() {
        val a = listOf(FieldValue(1, listOf(1, 2)), FieldValue(2, raw = "5"), FieldValue(3))
        val b = listOf(FieldValue(1, listOf(2, 1)), FieldValue(2, raw = "6"))
        assertEquals(setOf(2L), changedFieldIds(a, b))
        assertEquals(setOf(1L, 2L), changedFieldIds(a, emptyList()))
    }

    private val photo = PhotoMetadata(
        compoundId = 1, batch = "B1", values = listOf(FieldValue(1, listOf(10)), FieldValue(2, raw = "20")),
        note = "keep", generatedCode = "A-1", codeOverride = null,
    )

    @Test fun `per-photo edit patch only contains what changed`() {
        val patch = PhotoEdits.patch(photo, 1, "B1 ", listOf(FieldValue(1, listOf(11)), FieldValue(2, raw = "20")), "keep", "")
        assertNull(patch.compoundId)
        assertNull(patch.batch)
        assertNull(patch.note)
        assertNull(patch.codeOverride)
        assertEquals(listOf(FieldOp.Set(FieldValue(1, listOf(11)))), patch.fieldOps)
        val after = MetadataEditor.apply(photo, patch)
        assertEquals("keep", after.note)
        assertTrue(PhotoEdits.affectsCode(photo, after))
    }

    @Test fun `clearing a field and setting an override`() {
        val patch = PhotoEdits.patch(photo, 2, null, listOf(FieldValue(1, listOf(10))), null, "MANUAL")
        assertEquals(MetadataPatch.Change<Long?>(2L), patch.compoundId)
        assertEquals(MetadataPatch.Change<String?>(null), patch.batch)
        assertEquals(MetadataPatch.NoteChange.Replace(null), patch.note)
        assertEquals(listOf(FieldOp.Clear(2)), patch.fieldOps)
        val after = MetadataEditor.apply(photo, patch)
        assertEquals("MANUAL", after.effectiveCode)
        assertNull(after.note)
    }

    @Test fun `note only edit does not affect code`() {
        val after = MetadataEditor.apply(photo, MetadataPatch(note = MetadataPatch.NoteChange.Append("more")))
        assertFalse(PhotoEdits.affectsCode(photo, after))
    }

    @Test fun `skipped count ignores derived code`() {
        val r = PropagationResult(emptyMap(), mapOf(1L to listOf("code"), 2L to listOf("code", "field:3"), 3L to listOf("batch")))
        assertEquals(2, r.skippedPhotoCount())
    }
}
