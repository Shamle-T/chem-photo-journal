package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.naming.FileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class FileNamesTest {
    private val t = LocalDateTime.of(2026, 10, 7, 14, 32, 5)

    @Test fun `builds the spec example`() =
        assertEquals("ADASDA-CW7-NV1_2026-10-07_143205_01.jpg", FileNames.photoFileName("ADASDA-CW7-NV1", t, 1))

    @Test fun `falls back without a code`() =
        assertEquals("CPJ_2026-10-07_143205_12.jpg", FileNames.photoFileName(" ", t, 12))

    @Test fun `removes illegal characters and keeps extension`() =
        assertEquals("a_b_c_d.jpg", FileNames.sanitize("a/b:c*d.JPG"))

    @Test fun `collapses whitespace and trims dots`() =
        assertEquals("my_photo_name.png", FileNames.sanitize("  ..my   photo  name.png"))

    @Test fun `empty base becomes fallback`() = assertEquals("photo.jpg", FileNames.sanitize("???.jpg"))

    @Test fun `limits length`() {
        val s = FileNames.sanitize("x".repeat(300) + ".jpg")
        assertTrue(s.length <= 120)
        assertTrue(s.endsWith(".jpg"))
    }
}
