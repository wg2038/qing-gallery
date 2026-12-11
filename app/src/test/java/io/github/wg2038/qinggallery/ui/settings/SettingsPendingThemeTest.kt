package io.github.wg2038.qinggallery.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsPendingThemeTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun testDispatchers(): DispatcherProvider = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    /** SettingsViewModel init never touches the media repository in this scenario. */
    private fun fakeMediaRepository(): MediaRepository =
        Proxy.newProxyInstance(
            MediaRepository::class.java.classLoader,
            arrayOf(MediaRepository::class.java),
        ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as MediaRepository

    private class GatedPrefsRepo : PreferencesRepository {
        val settingsFlow = MutableStateFlow(UserGallerySettings())
        val themeGate = CompletableDeferred<Unit>()
        val persistedThemes = mutableListOf<QingThemeConfig>()

        override val settings: Flow<UserGallerySettings> = settingsFlow
        override val themeConfig: Flow<QingThemeConfig> = settingsFlow.map { it.themeConfig }
        override val gridDensityMode: Flow<GridDensityMode> = flowOf(GridDensityMode.STANDARD_3)
        override val albumGridColumns: Flow<AlbumGridColumns> = flowOf(AlbumGridColumns.TWO)
        override val hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val pinnedBucketIds: Flow<Set<Long>> = flowOf(emptySet())
        override val videoDefaultMuted: Flow<Boolean> = flowOf(true)
        override val videoAutoPlay: Flow<Boolean> = flowOf(true)
        override val trashRetentionDays: Flow<Int> = flowOf(30)
        override val stripExifOnShare: Flow<Boolean> = settingsFlow.map { it.stripExifOnShare }

        override suspend fun setThemeConfig(config: QingThemeConfig) {
            themeGate.await()
            persistedThemes += config
            settingsFlow.value = settingsFlow.value.copy(themeConfig = config)
        }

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

    @Test
    fun `non-theme updates still apply while a theme write is pending`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val prefsRepo = GatedPrefsRepo()
        val viewModel = SettingsViewModel(
            appContext = context,
            mediaRepository = fakeMediaRepository(),
            preferencesRepository = prefsRepo,
            securityStore = SecurityPreferencesStore(context),
            dispatchers = testDispatchers(),
        )
        runCurrent()
        assertTrue(viewModel.uiState.value.settings.stripExifOnShare)
        assertEquals(QingThemeMode.SYSTEM, viewModel.uiState.value.settings.themeConfig.themeMode)

        // Optimistic theme change; the DataStore write is gated open.
        viewModel.onIntent(SettingsIntent.ThemeModeChanged(QingThemeMode.DARK))
        runCurrent()
        assertEquals(QingThemeMode.DARK, viewModel.uiState.value.settings.themeConfig.themeMode)

        // An unrelated persisted change lands while the theme write is in
        // flight: it must apply immediately, with only the theme held back.
        prefsRepo.settingsFlow.value = prefsRepo.settingsFlow.value.copy(stripExifOnShare = false)
        runCurrent()
        assertFalse(viewModel.uiState.value.settings.stripExifOnShare)
        assertEquals(QingThemeMode.DARK, viewModel.uiState.value.settings.themeConfig.themeMode)

        // Releasing the gate lands the theme write and clears the pending hold.
        prefsRepo.themeGate.complete(Unit)
        runCurrent()
        assertEquals(QingThemeMode.DARK, prefsRepo.settingsFlow.value.themeConfig.themeMode)
        assertEquals(QingThemeMode.DARK, viewModel.uiState.value.settings.themeConfig.themeMode)
        assertFalse(viewModel.uiState.value.settings.stripExifOnShare)
    }

    @Test
    fun `rapid theme changes serialize writes and skip stale intermediate targets`() = runTest(testDispatcher) {
        val context: Application = ApplicationProvider.getApplicationContext()
        val prefsRepo = GatedPrefsRepo()
        val viewModel = SettingsViewModel(
            appContext = context,
            mediaRepository = fakeMediaRepository(),
            preferencesRepository = prefsRepo,
            securityStore = SecurityPreferencesStore(context),
            dispatchers = testDispatchers(),
        )
        runCurrent()

        // First write enters DataStore and blocks on themeGate.
        viewModel.onIntent(SettingsIntent.ThemeModeChanged(QingThemeMode.DARK))
        runCurrent()
        assertEquals(QingThemeMode.DARK, viewModel.uiState.value.settings.themeConfig.themeMode)

        // Rapid follow-up toggles while the first write is still in flight.
        viewModel.onIntent(SettingsIntent.AmoledChanged(true))
        viewModel.onIntent(SettingsIntent.ThemeModeChanged(QingThemeMode.LIGHT))
        runCurrent()
        assertEquals(QingThemeMode.LIGHT, viewModel.uiState.value.settings.themeConfig.themeMode)
        assertTrue(viewModel.uiState.value.settings.themeConfig.amoledPureBlack)

        // Releasing the gate finishes the in-flight write, skips the superseded intermediate
        // target, and persists the final state last without rolling back the UI.
        prefsRepo.themeGate.complete(Unit)
        runCurrent()
        assertEquals(2, prefsRepo.persistedThemes.size)
        assertEquals(QingThemeMode.DARK, prefsRepo.persistedThemes[0].themeMode)
        assertEquals(QingThemeMode.LIGHT, prefsRepo.persistedThemes[1].themeMode)
        assertTrue(prefsRepo.persistedThemes[1].amoledPureBlack)
        assertEquals(QingThemeMode.LIGHT, viewModel.uiState.value.settings.themeConfig.themeMode)
        assertTrue(viewModel.uiState.value.settings.themeConfig.amoledPureBlack)
    }
}
