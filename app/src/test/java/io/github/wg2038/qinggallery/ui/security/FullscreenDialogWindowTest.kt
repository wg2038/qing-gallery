package io.github.wg2038.qinggallery.ui.security

import android.app.Application
import android.view.WindowManager
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FullscreenDialogWindowTest {

    @Test
    @Suppress("DEPRECATION")
    fun `fullscreen dialog window opts into edge to edge drawing without contrast scrims`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val window = activity.window
        window.isNavigationBarContrastEnforced = true
        window.isStatusBarContrastEnforced = true

        configureFullscreenDialogWindow(window)

        val attrs = window.attributes
        assertTrue(
            attrs.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0,
        )
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, attrs.width)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, attrs.height)
        assertEquals(0f, attrs.dimAmount, 0f)
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
            attrs.layoutInDisplayCutoutMode,
        )
        assertEquals(0, attrs.fitInsetsTypes)
        assertEquals(0, attrs.fitInsetsSides)
        assertFalse(window.isNavigationBarContrastEnforced)
        assertFalse(window.isStatusBarContrastEnforced)
    }
}
