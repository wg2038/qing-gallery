package io.github.wg2038.qinggallery.ui.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QingOverlayRouteTest {

    @Test
    fun `shell root route is not an overlay page`() {
        assertFalse(isOverlayRoute(QingRoute.OVERLAY_EMPTY))
    }

    @Test
    fun `missing route is treated as the shell root`() {
        assertFalse(isOverlayRoute(null))
        assertFalse(isOverlayRoute(""))
    }

    @Test
    fun `secondary destinations are overlay pages`() {
        assertTrue(isOverlayRoute(QingRoute.SEARCH))
        assertTrue(isOverlayRoute(QingRoute.SETTINGS))
        assertTrue(isOverlayRoute(QingRoute.ABOUT))
        assertTrue(isOverlayRoute(QingRoute.LICENSES))
        assertTrue(isOverlayRoute(QingRoute.UPDATE_LOG))
        assertTrue(isOverlayRoute(QingRoute.PLACES_MAP))
        assertTrue(isOverlayRoute(QingRoute.DETAIL_PATTERN))
        assertTrue(isOverlayRoute(QingToolboxRoute.IMAGE_EDITOR_PATTERN))
        assertTrue(isOverlayRoute(QingToolboxRoute.VIDEO_EDITOR_PATTERN))
    }
}
