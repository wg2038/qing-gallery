package io.github.wg2038.qinggallery.ui.navigation

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.ui.editor.ImageEditorViewModel
import io.github.wg2038.qinggallery.ui.video.VideoEditorViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class, coil3.annotation.DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QingViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private class FakeMediaRepository : MediaRepository {
        override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
        override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(emptyList())
        override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = flowOf(emptyList())
        override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
        override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
        override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
        override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
        override suspend fun removeDeletedIds(ids: List<Long>) {}
        override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
        override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
        override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
        override suspend fun resetMissingLocationFlags() {}
        override suspend fun markLocationLabelsStale() {}
        override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
        override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
        override val main: CoroutineDispatcher = testDispatcher
    }

    private class TrackingViewModel(val tag: String) : ViewModel() {
        var cleared = false
        override fun onCleared() {
            cleared = true
            super.onCleared()
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `qingViewModel isolates instances by key and survives recomposition`() {
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var currentParam by mutableIntStateOf(1)
        val createdFirst = mutableListOf<TrackingViewModel>()
        val createdSecond = mutableListOf<TrackingViewModel>()

        try {
            activity.setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    val vm1 = qingViewModel(key = "detail_$currentParam") {
                        TrackingViewModel("param_$currentParam")
                    }
                    createdFirst.add(vm1)

                    val vm2 = qingViewModel(key = "detail_99") {
                        TrackingViewModel("param_99")
                    }
                    createdSecond.add(vm2)
                }
            }
            shadowOf(Looper.getMainLooper()).idle()

            // Same key across recomposition reuses exact same instance; different key creates a distinct instance
            assertNotSame(createdFirst.last(), createdSecond.last())
            val firstInstance = createdFirst.last()
            val secondInstance = createdSecond.last()

            currentParam = 2
            shadowOf(Looper.getMainLooper()).idle()

            assertNotSame(firstInstance, createdFirst.last())
            assertEquals("param_2", createdFirst.last().tag)
            assertSame(secondInstance, createdSecond.last())

            store.clear()
            assertTrue(firstInstance.cleared)
            assertTrue(secondInstance.cleared)
            assertFalse(firstInstance.viewModelScope.isActive)
        } finally {
            controller.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `popping NavHost destination cancels viewModelScope and triggers onCleared for editor ViewModels`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val appContext = activity.applicationContext
        val mediaRepo = FakeMediaRepository()
        val dispatchers = testDispatchers()
        val securityStore = SecurityPreferencesStore(appContext)

        lateinit var navController: NavHostController
        var capturedImageEditorVm: ImageEditorViewModel? = null
        var capturedVideoEditorVm: VideoEditorViewModel? = null

        try {
            activity.setContent {
                navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    composable("home") {}
                    composable("image_editor/7") {
                        capturedImageEditorVm = qingViewModel(key = "image_editor_7") {
                            ImageEditorViewModel(
                                initialMediaId = 7L,
                                appContext = appContext,
                                mediaRepository = mediaRepo,
                                dispatchers = dispatchers,
                            )
                        }
                    }
                    composable("video_editor/8") {
                        capturedVideoEditorVm = qingViewModel(key = "video_editor_8") {
                            VideoEditorViewModel(
                                initialMediaId = 8L,
                                appContext = appContext,
                                mediaRepository = mediaRepo,
                                dispatchers = dispatchers,
                            )
                        }
                    }
                }
            }
            shadowOf(Looper.getMainLooper()).idle()

            // Navigate to image editor -> pop back -> verify viewModelScope cancelled
            navController.navigate("image_editor/7")
            shadowOf(Looper.getMainLooper()).idle()
            val imageVm = requireNotNull(capturedImageEditorVm)
            assertTrue(imageVm.viewModelScope.isActive)
            navController.popBackStack()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(imageVm.viewModelScope.isActive)

            // Navigate to video editor -> pop back -> verify viewModelScope cancelled
            navController.navigate("video_editor/8")
            shadowOf(Looper.getMainLooper()).idle()
            val videoVm = requireNotNull(capturedVideoEditorVm)
            assertTrue(videoVm.viewModelScope.isActive)
            navController.popBackStack()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(videoVm.viewModelScope.isActive)
        } finally {
            controller.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `popOverlayWithoutReveal suppresses reveal only when pop succeeds`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        lateinit var navController: NavHostController
        try {
            activity.setContent {
                navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = QingRoute.OVERLAY_EMPTY,
                    enterTransition = { EnterTransition.None },
                    exitTransition = { ExitTransition.None },
                    popEnterTransition = { EnterTransition.None },
                    popExitTransition = { ExitTransition.None },
                ) {
                    composable(QingRoute.OVERLAY_EMPTY) {}
                    composable(QingToolboxRoute.VIDEO_EDITOR_PATTERN) {}
                }
            }
            shadowOf(Looper.getMainLooper()).idle()

            val calls = mutableListOf<Boolean>()
            val suppressor: (Boolean) -> Unit = { calls += it }

            // On OVERLAY_EMPTY, pop fails and suppression is rolled back.
            assertFalse(navController.popOverlayWithoutReveal(suppressor, requireResumed = false))
            assertEquals(listOf(true, false), calls)

            calls.clear()
            navController.navigate(QingToolboxRoute.videoEditor(42L))
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue(navController.popOverlayWithoutReveal(suppressor, requireResumed = false))
            assertEquals(listOf(true), calls)
            assertEquals(QingRoute.OVERLAY_EMPTY, navController.currentDestination?.route)
        } finally {
            controller.destroy()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
