package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.history.FieldChange
import com.shamle.chemphotojournal.core.history.JsonDiff
import com.shamle.chemphotojournal.core.history.ManualEntryText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JsonDiffTest {
    @Test fun `flattens nested objects and arrays`() {
        val flat = JsonDiff.flatten("""{"a":1,"b":{"c":"x","d":null},"l":[{"k":true},{"k":false}],"e":[]}""")!!
        assertEquals("1", flat["a"])
        assertEquals("x", flat["b.c"])
        assertNull(flat["b.d"])
        assertTrue(flat.containsKey("b.d"))
        assertEquals("true", flat["l[0].k"])
        assertEquals("false", flat["l[1].k"])
        assertEquals("[]", flat["e"])
    }

    @Test fun `non json is not flattened`() {
        assertNull(JsonDiff.flatten("favorite=true"))
        assertNull(JsonDiff.flatten("42"))
        assertNull(JsonDiff.flatten(null))
        assertNull(JsonDiff.flatten("  "))
    }

    @Test fun `lists only changed keys`() {
        val d = JsonDiff.diff("""{"name":"A","code":"X","n":1}""", """{"name":"B","code":"X","n":1}""")
        assertEquals(listOf(FieldChange("name", "A", "B")), d)
    }

    @Test fun `added and removed keys`() {
        val d = JsonDiff.diff("""{"a":1,"gone":"x"}""", """{"a":1,"new":"y"}""")
        assertEquals(listOf(FieldChange("gone", "x", null), FieldChange("new", null, "y")), d)
    }

    @Test fun `null to value is a change`() {
        val d = JsonDiff.diff("""{"note":null}""", """{"note":"hi"}""")
        assertEquals(listOf(FieldChange("note", null, "hi")), d)
    }

    @Test fun `creation shows every field as new`() {
        val d = JsonDiff.diff(null, """{"a":1,"b":"x"}""")
        assertEquals(listOf(FieldChange("a", null, "1"), FieldChange("b", null, "x")), d)
    }

    @Test fun `ignores noisy keys by last segment`() {
        val d = JsonDiff.diff("""{"photo":{"updatedAt":1,"note":"a"}}""", """{"photo":{"updatedAt":2,"note":"b"}}""", setOf("updatedAt"))
        assertEquals(listOf(FieldChange("photo.note", "a", "b")), d)
    }

    @Test fun `array element changes are indexed`() {
        val d = JsonDiff.diff("""{"values":[{"fieldId":1,"raw":"a"}]}""", """{"values":[{"fieldId":1,"raw":"b"},{"fieldId":2,"raw":"c"}]}""")
        assertEquals(
            listOf(
                FieldChange("values[0].raw", "a", "b"),
                FieldChange("values[1].fieldId", null, "2"),
                FieldChange("values[1].raw", null, "c"),
            ), d,
        )
    }

    @Test fun `plain text falls back to a single raw change`() {
        assertEquals(listOf(FieldChange(JsonDiff.RAW, "favorite=false", "favorite=true")), JsonDiff.diff("favorite=false", "favorite=true"))
        assertTrue(JsonDiff.diff("same", "same").isEmpty())
        assertTrue(JsonDiff.diff(null, null).isEmpty())
    }

    @Test fun `humanizes paths`() {
        assertEquals("Code override", JsonDiff.humanize("codeOverride"))
        assertEquals("Photo · Batch number", JsonDiff.humanize("photo.batchNumber"))
        assertEquals("Values 2 · Raw", JsonDiff.humanize("values[1].raw"))
        assertEquals("Value", JsonDiff.humanize(JsonDiff.RAW))
    }
}

class ManualEntryTextTest {
    @Test fun `title and text are kept apart`() {
        val s = ManualEntryText.build(" Centrifuge ", " spun at 7000 ")
        assertEquals(ManualEntryText.Stored("Centrifuge", "spun at 7000"), s)
        assertEquals(ManualEntryText.Parts("Centrifuge", "spun at 7000"), ManualEntryText.split(s.summary, s.body))
    }

    @Test fun `without a title the first line is the headline`() {
        val s = ManualEntryText.build("", "First line\nsecond line")
        assertEquals("First line", s.summary)
        assertEquals("First line\nsecond line", s.body)
        assertEquals(ManualEntryText.Parts("", "First line\nsecond line"), ManualEntryText.split(s.summary, s.body))
    }

    @Test fun `title only entry`() {
        val s = ManualEntryText.build("Cleaned the rotor", "")
        assertEquals(ManualEntryText.Stored("Cleaned the rotor", null), s)
        assertEquals(ManualEntryText.Parts("Cleaned the rotor", ""), ManualEntryText.split(s.summary, s.body))
    }

    @Test fun `validity`() {
        assertTrue(ManualEntryText.isValid("", "x"))
        assertTrue(ManualEntryText.isValid("t", ""))
        assertTrue(!ManualEntryText.isValid(" ", "\n"))
    }
}
