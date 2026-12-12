package io.github.wg2038.qinggallery.ui.viewer.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerOverflowMenuTest {

    @Test
    fun `overflow button only renders when the menu would have items`() {
        // Plain video: the menu is empty, so no three-dot button at all.
        assertEquals(false, shouldShowViewerOverflowMenu(showOverflowMenu = true, isImage = false, isMotionPhoto = false))
        // Images keep the wallpaper action; motion photos keep export and still-frame actions.
        assertEquals(true, shouldShowViewerOverflowMenu(showOverflowMenu = true, isImage = true, isMotionPhoto = false))
        assertEquals(true, shouldShowViewerOverflowMenu(showOverflowMenu = true, isImage = false, isMotionPhoto = true))
        assertEquals(true, shouldShowViewerOverflowMenu(showOverflowMenu = true, isImage = true, isMotionPhoto = true))
        // The caller-side gate (trash viewer) still wins over media type.
        assertEquals(false, shouldShowViewerOverflowMenu(showOverflowMenu = false, isImage = true, isMotionPhoto = true))
        assertEquals(false, shouldShowViewerOverflowMenu(showOverflowMenu = false, isImage = false, isMotionPhoto = false))
    }
}
