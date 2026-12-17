package io.github.wg2038.qinggallery.ui.viewer.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExifInfoBottomSheetTest {

    @Test
    fun `dismiss decision honors fling velocity and drag threshold`() {
        assertTrue(
            shouldDismissExifSheet(
                velocityY = 1_000f,
                dragOffsetY = 0f,
                sheetHeightPx = 1_200f,
                dismissThresholdCapPx = 324f,
                flingVelocityThresholdPx = 650f,
            ),
        )
        assertTrue(
            shouldDismissExifSheet(
                velocityY = 0f,
                dragOffsetY = 330f,
                sheetHeightPx = 1_200f,
                dismissThresholdCapPx = 324f,
                flingVelocityThresholdPx = 650f,
            ),
        )
        assertFalse(
            shouldDismissExifSheet(
                velocityY = 200f,
                dragOffsetY = 200f,
                sheetHeightPx = 1_200f,
                dismissThresholdCapPx = 324f,
                flingVelocityThresholdPx = 650f,
            ),
        )
    }

    @Test
    fun `gesture exit target falls back to fallback height and never moves backward`() {
        assertEquals(
            900f,
            resolveExifGestureExitTargetPx(
                sheetHeightPx = 900f,
                fallbackHeightPx = 1_200f,
                dragOffsetY = 300f,
            ),
            0f,
        )
        assertEquals(
            1_200f,
            resolveExifGestureExitTargetPx(
                sheetHeightPx = 0f,
                fallbackHeightPx = 1_200f,
                dragOffsetY = 300f,
            ),
            0f,
        )
        assertEquals(
            1_400f,
            resolveExifGestureExitTargetPx(
                sheetHeightPx = 900f,
                fallbackHeightPx = 1_200f,
                dragOffsetY = 1_400f,
            ),
            0f,
        )
    }
    @Test
    fun `gesture exit spring converges with an explicit pixel threshold`() {
        assertEquals(1.5f, EXIF_GESTURE_EXIT_VISIBILITY_THRESHOLD, 0f)
    }

}
