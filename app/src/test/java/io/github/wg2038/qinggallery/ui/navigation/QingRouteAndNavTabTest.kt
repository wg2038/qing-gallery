package io.github.wg2038.qinggallery.ui.navigation

import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.shell.QingMainTab
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingRouteAndNavTabTest {

    @Test
    fun `primary navigation exposes Photos, Albums, and Tools in order`() {
        assertEquals(
            listOf(QingMainTab.PHOTOS, QingMainTab.ALBUMS, QingMainTab.TOOLS),
            QingMainTab.entries,
        )
    }

    @Test
    fun `secondary and viewer route builders format parameters properly`() {
        assertEquals("search", QingRoute.SEARCH)
        assertEquals("about", QingRoute.ABOUT)
        assertEquals("update_log", QingRoute.UPDATE_LOG)
        assertEquals("viewer/42?scope=timeline", QingRoute.viewer(42L, "timeline"))
        assertEquals(
            "collection/CUSTOM_ALBUM/9?title=Travel%202026",
            QingRoute.collectionDetail(CollectionTarget.CUSTOM_ALBUM, 9L, "Travel 2026"),
        )
    }
}
