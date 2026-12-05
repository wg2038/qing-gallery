package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsM3eComponentsTest {

    @Test
    fun `segmented position and corner radii match M3E 24dp outer and 4dp inner spec`() {
        assertEquals(SegmentedItemPosition.SINGLE, resolveSegmentedPosition(0, 1))
        assertEquals(SegmentedItemPosition.FIRST, resolveSegmentedPosition(0, 3))
        assertEquals(SegmentedItemPosition.MIDDLE, resolveSegmentedPosition(1, 3))
        assertEquals(SegmentedItemPosition.LAST, resolveSegmentedPosition(2, 3))

        assertEquals(RoundedCornerShape(24.dp), segmentedItemShape(SegmentedItemPosition.SINGLE))
        assertEquals(
            RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
            segmentedItemShape(SegmentedItemPosition.FIRST),
        )
        assertEquals(RoundedCornerShape(4.dp), segmentedItemShape(SegmentedItemPosition.MIDDLE))
        assertEquals(
            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp),
            segmentedItemShape(SegmentedItemPosition.LAST),
        )
    }

    @Test
    fun `connected button group morphs all corners to full capsule when selected`() {
        assertEquals(
            ConnectedButtonCorners(20.dp, 6.dp, 20.dp, 6.dp),
            computeConnectedButtonTargetCorners(index = 0, count = 3, selected = false),
        )
        assertEquals(
            ConnectedButtonCorners(6.dp, 6.dp, 6.dp, 6.dp),
            computeConnectedButtonTargetCorners(index = 1, count = 3, selected = false),
        )
        assertEquals(
            ConnectedButtonCorners(6.dp, 20.dp, 6.dp, 20.dp),
            computeConnectedButtonTargetCorners(index = 2, count = 3, selected = false),
        )
        assertEquals(
            ConnectedButtonCorners(24.dp, 24.dp, 24.dp, 24.dp),
            computeConnectedButtonTargetCorners(index = 1, count = 3, selected = true),
        )
    }

    @Test
    fun `trash retention options normalize legacy values into 15, 30, or 60 days`() {
        assertEquals(15, normalizeTrashRetentionOption(7))
        assertEquals(15, normalizeTrashRetentionOption(15))
        assertEquals(30, normalizeTrashRetentionOption(0))
        assertEquals(30, normalizeTrashRetentionOption(30))
        assertEquals(60, normalizeTrashRetentionOption(60))
    }
}
