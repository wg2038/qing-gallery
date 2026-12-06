package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import io.github.wg2038.qinggallery.ui.navigation.qingViewModel
import kotlinx.coroutines.isActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ViewerSharedBoundsRegistryTest {

    private fun advanceComposeFrames() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private class OverlayScopedVm : ViewModel() {
        var cleared = false
        override fun onCleared() {
            cleared = true
            super.onCleared()
        }
    }

    @Test
    fun `registry registers, retrieves, and unregisters bounds without leaking stale owners`() {
        val registry = ViewerSharedBoundsRegistry()
        val rect1 = Rect(10f, 20f, 110f, 120f)
        val rect2 = Rect(200f, 300f, 300f, 400f)
        val oldOwner = Any()
        val newOwner = Any()

        registry.register(42L, rect1, oldOwner)
        assertEquals(rect1, registry.boundsFor(42L))

        // New screen mounts and registers same mediaId before old screen finishes exit disposal
        registry.register(42L, rect2, newOwner)
        registry.unregister(42L, oldOwner)
        assertEquals(rect2, registry.boundsFor(42L))

        // Active owner disposal clears entry cleanly
        registry.unregister(42L, newOwner)
        assertNull(registry.boundsFor(42L))

        registry.register(7L, rect1)
        registry.hiddenMediaId = 7L
        assertEquals(7L, registry.hiddenMediaId)
        registry.unregister(7L)
        assertNull(registry.boundsFor(7L))
    }

    @Test
    fun `registerViewerThumbnailBounds tracks positioned rect, hides tile, and clears on disposal`() {
        val registry = ViewerSharedBoundsRegistry()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity = controller.get()
        var showTile by mutableStateOf(true)

        activity.setContent {
            CompositionLocalProvider(LocalViewerBoundsRegistry provides registry) {
                if (showTile) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .registerViewerThumbnailBounds(mediaId = 99L),
                    )
                }
            }
        }
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        decor.layout(0, 0, 1080, 1920)
        advanceComposeFrames()

        val bounds = registry.boundsFor(99L)
        assertNotNull(bounds)
        assertTrue(bounds!!.width > 0f && bounds.height > 0f)
        assertFalse(registry.isViewerActive)

        showTile = false
        advanceComposeFrames()
        assertNull(registry.boundsFor(99L))
    }

    @Test
    fun `overlay ViewModelStore clears ViewModel and resets hiddenMediaId on session close`() {
        val registry = ViewerSharedBoundsRegistry()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        var sessionId by mutableStateOf<Long?>(1L)
        var capturedVm: OverlayScopedVm? = null

        activity.setContent {
            sessionId?.let { id ->
                key(id) {
                    val storeOwner = remember {
                        object : ViewModelStoreOwner {
                            override val viewModelStore = ViewModelStore()
                        }
                    }
                    DisposableEffect(storeOwner) {
                        onDispose {
                            storeOwner.viewModelStore.clear()
                            registry.hiddenMediaId = null
                        }
                    }
                    CompositionLocalProvider(LocalViewModelStoreOwner provides storeOwner) {
                        capturedVm = qingViewModel(key = "overlay_$id") { OverlayScopedVm() }
                        registry.hiddenMediaId = 55L
                    }
                }
            }
        }
        advanceComposeFrames()

        val vm = requireNotNull(capturedVm)
        assertTrue(vm.viewModelScope.isActive)
        assertFalse(vm.cleared)
        assertEquals(55L, registry.hiddenMediaId)

        sessionId = null
        advanceComposeFrames()

        assertTrue(vm.cleared)
        assertFalse(vm.viewModelScope.isActive)
        assertNull(registry.hiddenMediaId)
    }
}
