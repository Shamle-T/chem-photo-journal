package com.shamle.chemphotojournal.core

import com.shamle.chemphotojournal.core.compare.CompareLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class CompareLayoutTest {
    @Test fun `two photos stack in portrait`() = assertEquals(listOf(1, 1), CompareLayout.forCount(2, false).rows)
    @Test fun `two photos side by side in landscape`() = assertEquals(listOf(2), CompareLayout.forCount(2, true).rows)
    @Test fun `three photos one large two small in portrait`() {
        val l = CompareLayout.forCount(3, false)
        assertEquals(listOf(1, 2), l.rows)
        assertEquals(true, l.rowWeights[0] > l.rowWeights[1])
    }
    @Test fun `three photos in a row in landscape`() = assertEquals(listOf(3), CompareLayout.forCount(3, true).rows)
    @Test fun `four photos are a grid`() {
        assertEquals(listOf(2, 2), CompareLayout.forCount(4, false).rows)
        assertEquals(listOf(2, 2), CompareLayout.forCount(4, true).rows)
    }
    @Test fun `pane count always matches and is clamped`() {
        for (n in 1..4) for (land in listOf(true, false)) assertEquals(n, CompareLayout.forCount(n, land).paneCount)
        assertEquals(4, CompareLayout.forCount(9, false).paneCount)
        assertEquals(1, CompareLayout.forCount(0, false).paneCount)
    }
    @Test fun `parse ids`() {
        assertEquals(listOf(3L, 1L, 2L), CompareLayout.parseIds("3,1,x,2,3"))
        assertEquals(listOf(1L, 2L, 3L, 4L), CompareLayout.parseIds("1,2,3,4,5,6"))
        assertEquals(emptyList<Long>(), CompareLayout.parseIds(null))
    }
}
