package io.github.wg2038.qinggallery.ui.photos.components

import io.github.wg2038.qinggallery.domain.usecase.FastScrollSection
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineFastScrollerTest {

    private fun section(entryIndex: Int, label: String = "S$entryIndex") =
        FastScrollSection(entryIndex = entryIndex, label = label, itemCountInSection = 1)

    @Test
    fun `findSectionIndexForEntry handles empty, single, boundary, and out-of-range targets`() {
        assertEquals(-1, findSectionIndexForEntry(emptyList(), 0))
        assertEquals(-1, findSectionIndexForEntry(emptyList(), 10))

        val single = listOf(section(5))
        assertEquals(0, findSectionIndexForEntry(single, 0))
        assertEquals(0, findSectionIndexForEntry(single, 5))
        assertEquals(0, findSectionIndexForEntry(single, 99))

        val sections = listOf(section(0), section(12), section(25), section(40))
        assertEquals(0, findSectionIndexForEntry(sections, -1))
        assertEquals(0, findSectionIndexForEntry(sections, 0))
        assertEquals(0, findSectionIndexForEntry(sections, 11))
        assertEquals(1, findSectionIndexForEntry(sections, 12))
        assertEquals(1, findSectionIndexForEntry(sections, 24))
        assertEquals(2, findSectionIndexForEntry(sections, 25))
        assertEquals(2, findSectionIndexForEntry(sections, 39))
        assertEquals(3, findSectionIndexForEntry(sections, 40))
        assertEquals(3, findSectionIndexForEntry(sections, 1000))
    }

    @Test
    fun `findSectionIndexForEntry returns last index on duplicate entryIndex and matches linear scan`() {
        val duplicates = listOf(section(0), section(10, "A"), section(10, "B"), section(20))
        assertEquals(2, findSectionIndexForEntry(duplicates, 10))
        assertEquals(2, findSectionIndexForEntry(duplicates, 15))

        val large = (0 until 500).map { i -> section(entryIndex = i * 7, label = "L$i") }
        for (target in listOf(0, 1, 6, 7, 8, 700, 1750, 3492, 3493, 5000)) {
            val expected = large.indexOfLast { it.entryIndex <= target }.coerceAtLeast(0)
            assertEquals("target=$target", expected, findSectionIndexForEntry(large, target))
        }
    }
}
