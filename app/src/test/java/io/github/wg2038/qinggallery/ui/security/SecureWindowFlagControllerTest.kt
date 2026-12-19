package io.github.wg2038.qinggallery.ui.security

import android.app.Activity
import android.app.Application
import android.view.WindowManager
import io.github.wg2038.qinggallery.ui.viewer.shouldHoistTrashUndoSnackbar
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
class SecureWindowFlagControllerTest {

    @Test
    fun `flag secure stays active until every holder releases`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val window = activity.window

        SecureWindowFlagController.acquire(window)
        SecureWindowFlagController.acquire(window)
        assertEquals(2, SecureWindowFlagController.activeCount(window))
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)

        // First holder disposes (e.g. AppLockOverlay) while second holder remains active.
        SecureWindowFlagController.release(window)
        assertEquals(1, SecureWindowFlagController.activeCount(window))
        assertTrue((window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)

        // Final holder releases -> FLAG_SECURE is cleared.
        SecureWindowFlagController.release(window)
        assertEquals(0, SecureWindowFlagController.activeCount(window))
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
    }

    @Test
    fun `last-item viewer trash hoists undo snackbar above closing viewer`() {
        assertTrue(shouldHoistTrashUndoSnackbar(currentItemCount = 1, trashedItemCount = 1))
        assertTrue(shouldHoistTrashUndoSnackbar(currentItemCount = 0, trashedItemCount = 1))
        assertFalse(shouldHoistTrashUndoSnackbar(currentItemCount = 2, trashedItemCount = 1))
    }
}
