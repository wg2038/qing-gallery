package io.github.wg2038.qinggallery.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.MainActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaScanState
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.TimelineEntry
import io.github.wg2038.qinggallery.ui.photos.PhotosIntent
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
class LanguageSwitchConfigTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
        override val main: CoroutineDispatcher = testDispatcher
    }

    @Test
    fun `MainActivity handles locale and layoutDirection config changes in-place without recreate`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val info = app.packageManager.getActivityInfo(
            ComponentName(app, MainActivity::class.java),
            0,
        )
        assertTrue(
            "MainActivity must handle CONFIG_LOCALE to avoid window recreation flicker",
            (info.configChanges and ActivityInfo.CONFIG_LOCALE) != 0,
        )
        assertTrue(
            "MainActivity must handle CONFIG_LAYOUT_DIRECTION alongside CONFIG_LOCALE",
            (info.configChanges and ActivityInfo.CONFIG_LAYOUT_DIRECTION) != 0,
        )
    }

    @Test
    fun `compose stringResource updates in-place on configuration locale change`() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var renderedLabel = ""

        try {
            val composeView = ComposeView(activity).apply {
                setContent {
                    renderedLabel = stringResource(R.string.settings_language)
                    Text(renderedLabel)
                }
            }
            activity.setContentView(composeView)
            shadowOf(activity.mainLooper).idle()
            assertEquals("Language", renderedLabel)

            val zhConfig = Configuration(activity.resources.configuration).apply {
                setLocales(LocaleList(Locale.SIMPLIFIED_CHINESE))
            }
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(zhConfig, activity.resources.displayMetrics)
            activity.window.decorView.dispatchConfigurationChanged(zhConfig)
            shadowOf(activity.mainLooper).idle()

            assertEquals("应用语言", renderedLabel)
        } finally {
            controller.destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun `PhotosViewModel refreshes timeline date headers when RefreshDateFormatter is dispatched`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val nowMillis = System.currentTimeMillis()
        val item = MediaItem(
            id = 1L,
            bucketId = 1L,
            bucketName = "Camera",
            displayName = "IMG_1.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            width = 1000,
            height = 1000,
            sizeBytes = 1024L,
            dateTakenMillis = nowMillis,
            dateAddedSeconds = nowMillis / 1000L,
            dateModifiedSeconds = nowMillis / 1000L,
            durationMillis = 0L,
            relativePath = "DCIM/Camera/",
            contentUri = "content://media/external/file/1",
            isFavorite = false,
            isTrashed = false,
        )
        val mediaRepo = object : MediaRepository {
            override val scanState: StateFlow<MediaScanState> = MutableStateFlow(MediaScanState())
            override fun observeTimelineMedia(): Flow<List<MediaItem>> = flowOf(listOf(item))
            override fun observeAllIndexedMedia(): Flow<List<MediaItem>> = flowOf(listOf(item))
            override fun observePagedTimelineMedia() = throw UnsupportedOperationException()
            override fun searchFtsText(rawQuery: String): Flow<List<MediaItem>> = flowOf(emptyList())
            override suspend fun syncWithMediaStore(forceFullScan: Boolean) {}
            override suspend fun applyFavoriteState(ids: List<Long>, isFavorite: Boolean) {}
            override suspend fun applyTrashedState(ids: List<Long>, isTrashed: Boolean) {}
            override suspend fun removeDeletedIds(ids: List<Long>) {}
            override suspend fun updateLocationMetadata(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?) {}
            override suspend fun updateDHash(id: Long, dHash: Long) {}
            override suspend fun getImagesMissingDHash(limit: Int): List<MediaItem> = emptyList()
            override suspend fun getMediaNeedingLocationScan(limit: Int): List<MediaItem> = emptyList()
            override suspend fun updateLocationScanResult(id: Long, latitude: Double?, longitude: Double?, locationLabel: String?, geocodeStatus: Int) {}
            override suspend fun resetMissingLocationFlags() {}
            override suspend fun getTrashedMedia(): List<MediaItem> = emptyList()
            override suspend fun getMediaByIds(ids: List<Long>): List<MediaItem> = emptyList()
        }
        val prefsRepo = object : PreferencesRepository {
            override val settings: Flow<UserGallerySettings> = flowOf(UserGallerySettings())
            override val themeConfig: Flow<QingThemeConfig> = flowOf(QingThemeConfig())
            override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
            override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
            override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
            override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
            override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
            override val videoAutoPlay: Flow<Boolean> = flowOf(true)
            override val trashRetentionDays: Flow<Int> = flowOf(30)
            override val stripExifOnShare: Flow<Boolean> = flowOf(false)
            override suspend fun setThemeConfig(config: QingThemeConfig) {}
            override suspend fun setGridDensityMode(mode: GridDensityMode) {}
            override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {}
            override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {}
            override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {}
            override suspend fun setVideoDefaultMuted(muted: Boolean) {}
            override suspend fun setVideoAutoPlay(autoPlay: Boolean) {}
            override suspend fun setTrashRetentionDays(days: Int) {}
            override suspend fun setStripExifOnShare(strip: Boolean) {}
            override suspend fun setPendingExpiredTrashCount(count: Int) {}
        }
        val vaultRepo = object : LockedVaultRepository {
            override fun observeVaultItems(): Flow<List<VaultMediaItem>> = flowOf(emptyList())
            override suspend fun refreshFromDisk() {}
            override suspend fun stageEncryptMedia(items: List<MediaItem>): List<VaultMediaItem> = emptyList()
            override suspend fun stageEncryptMediaDetailed(items: List<MediaItem>): List<Pair<MediaItem, VaultMediaItem>> = emptyList()
            override suspend fun rollbackStaged(vaultIds: List<String>) {}
            override suspend fun restoreToPublicGallery(items: List<VaultMediaItem>): Int = 0
            override suspend fun deletePermanently(vaultIds: List<String>) {}
            override suspend fun decryptThumbnailBytes(vaultId: String): ByteArray? = null
            override suspend fun decryptMediaBytes(vaultId: String): ByteArray? = null
            override fun getEncryptedBlobFile(vaultId: String): File = File("/dev/null")
        }
        val dispatchers = testDispatchers()
        val vm = PhotosViewModel(
            appContext = app,
            mediaRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            vaultMoveCoordinator = VaultMoveCoordinator(
                appContext = app,
                securityStore = SecurityPreferencesStore(app),
                vaultRepository = vaultRepo,
                mediaRepository = mediaRepo,
                dispatchers = dispatchers,
            ),
            dispatchers = dispatchers,
        )

        try {
            val initialHeader = vm.uiState.value.timelineFeed.entries.first() as TimelineEntry.DateHeader
            assertEquals("Today", initialHeader.title)

            vm.onIntent(
                PhotosIntent.RefreshDateFormatter(
                    todayLabel = "今天",
                    yesterdayLabel = "昨天",
                    locale = Locale.SIMPLIFIED_CHINESE,
                ),
            )
            val updatedHeader = vm.uiState.value.timelineFeed.entries.first() as TimelineEntry.DateHeader
            assertEquals("今天", updatedHeader.title)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
