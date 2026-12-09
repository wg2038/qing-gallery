package io.github.wg2038.qinggallery.ui.viewer

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import io.github.wg2038.qinggallery.ui.navigation.qingViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ViewerSharedBoundsRegistryTest {

    private class OverlayScopedVm : ViewModel() {
        var cleared = false
        override fun onCleared() {
            cleared = true
            super.onCleared()
        }
    }

    private inline fun runComposeTest(
        visible: Boolean = false,
        block: (
            activity: ComponentActivity,
            composeView: ComposeView,
            advanceFrame: () -> Unit,
        ) -> Unit,
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        if (visible) controller.visible()
        val activity = controller.get()
        val frameClock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher() + frameClock)
        val recomposer = Recomposer(scope.coroutineContext)
        val job = scope.launch { recomposer.runRecomposeAndApplyChanges() }
        val composeView = ComposeView(activity).apply {
            setParentCompositionContext(recomposer)
        }
        try {
            activity.setContentView(composeView)
            var frameTimeNanos = 0L
            val advanceFrame = {
                Snapshot.sendApplyNotifications()
                frameTimeNanos += 16_000_000L
                frameClock.sendFrame(frameTimeNanos)
                shadowOf(Looper.getMainLooper()).idle()
            }
            block(activity, composeView, advanceFrame)
        } finally {
            recomposer.close()
            job.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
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
        var showTile by mutableStateOf(true)

        runComposeTest(visible = true) { activity, composeView, advanceFrame ->
            composeView.setContent {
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
            advanceFrame()
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 1920)
            advanceFrame()

            val bounds = registry.boundsFor(99L)
            assertNotNull(bounds)
            assertTrue(bounds!!.width > 0f && bounds.height > 0f)
            assertFalse(registry.isViewerActive)

            showTile = false
            advanceFrame()
            assertNull(registry.boundsFor(99L))
        }
    }

    @Test
    fun `recycled thumbnail re-registers the slot for the new media and drops the old one`() {
        val registry = ViewerSharedBoundsRegistry()
        var mediaId by mutableStateOf(1L)

        runComposeTest(visible = true) { activity, composeView, advanceFrame ->
            composeView.setContent {
                CompositionLocalProvider(LocalViewerBoundsRegistry provides registry) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .registerViewerThumbnailBounds(mediaId = mediaId),
                    )
                }
            }
            advanceFrame()
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 1920)
            advanceFrame()

            val firstBounds = registry.boundsFor(1L)
            assertNotNull(firstBounds)

            // LazyGrid reuses the same tile composition for a different item without re-measuring.
            mediaId = 2L
            advanceFrame()

            assertNull(registry.boundsFor(1L))
            assertEquals(firstBounds, registry.boundsFor(2L))
        }
    }

    @Test
    fun `hiding the active media does not unregister its slot`() {
        val registry = ViewerSharedBoundsRegistry()

        runComposeTest(visible = true) { activity, composeView, advanceFrame ->
            composeView.setContent {
                CompositionLocalProvider(LocalViewerBoundsRegistry provides registry) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .registerViewerThumbnailBounds(mediaId = 8L),
                    )
                }
            }
            advanceFrame()
            val decor = activity.window.decorView
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, 1080, 1920)
            advanceFrame()

            registry.isViewerActive = true
            registry.hiddenMediaId = 8L
            advanceFrame()

            // The tile keeps its slot so the viewer can still fly back to it while it is hidden.
            assertNotNull(registry.boundsFor(8L))

            registry.hiddenMediaId = null
            advanceFrame()
            assertNotNull(registry.boundsFor(8L))
        }
    }

    @Test
    fun `overlay ViewModelStore clears ViewModel and resets hiddenMediaId on session close`() {
        val registry = ViewerSharedBoundsRegistry()
        var sessionId by mutableStateOf<Long?>(1L)
        var capturedVm: OverlayScopedVm? = null

        runComposeTest { _, composeView, advanceFrame ->
            composeView.setContent {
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
            advanceFrame()

            val vm = requireNotNull(capturedVm)
            assertTrue(vm.viewModelScope.isActive)
            assertFalse(vm.cleared)
            assertEquals(55L, registry.hiddenMediaId)

            sessionId = null
            advanceFrame()

            assertTrue(vm.cleared)
            assertFalse(vm.viewModelScope.isActive)
            assertNull(registry.hiddenMediaId)
        }
    }

    @Test
    fun `replacing active viewer session mid-close preserves new hiddenMediaId and disposes old store`() {
        val registry = ViewerSharedBoundsRegistry()
        data class Session(val sessionId: Long, val mediaId: Long)
        var session by mutableStateOf<Session?>(Session(1L, 10L))
        val createdVms = mutableListOf<OverlayScopedVm>()

        runComposeTest { _, composeView, advanceFrame ->
            composeView.setContent {
                registry.isViewerActive = session != null
                session?.let { current ->
                    key(current.sessionId) {
                        val storeOwner = remember {
                            object : ViewModelStoreOwner {
                                override val viewModelStore = ViewModelStore()
                            }
                        }
                        DisposableEffect(storeOwner, current.sessionId) {
                            onDispose {
                                storeOwner.viewModelStore.clear()
                                if (session == null || session?.sessionId == current.sessionId) {
                                    registry.hiddenMediaId = null
                                }
                            }
                        }
                        CompositionLocalProvider(LocalViewModelStoreOwner provides storeOwner) {
                            val vm = qingViewModel(key = "overlay_${current.sessionId}") { OverlayScopedVm() }
                            if (vm !in createdVms) createdVms.add(vm)
                            registry.hiddenMediaId = current.mediaId
                        }
                    }
                }
            }
            advanceFrame()

            assertEquals(10L, registry.hiddenMediaId)
            assertEquals(1, createdVms.size)
            val firstVm = createdVms[0]
            assertTrue(firstVm.viewModelScope.isActive)

            // User taps another thumbnail immediately while first session was closing
            registry.hiddenMediaId = 20L
            session = Session(2L, 20L)
            advanceFrame()

            assertTrue(firstVm.cleared)
            assertFalse(firstVm.viewModelScope.isActive)
            assertEquals(2, createdVms.size)
            val secondVm = createdVms[1]
            assertTrue(secondVm.viewModelScope.isActive)
            // Old session disposal must NOT clear the new session's hiddenMediaId
            assertEquals(20L, registry.hiddenMediaId)
            assertTrue(registry.isViewerActive)

            // Closing second session cleanly clears everything
            session = null
            advanceFrame()

            assertTrue(secondVm.cleared)
            assertNull(registry.hiddenMediaId)
            assertFalse(registry.isViewerActive)
        }
    }
}
