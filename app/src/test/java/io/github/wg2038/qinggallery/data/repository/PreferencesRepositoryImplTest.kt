package io.github.wg2038.qinggallery.data.repository

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PreferencesRepositoryImplTest {

    @Test
    fun `explicit theme choice is never overwritten by the init palette migration`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        // Construction launches the one-time palette migration on IO; writing
        // the theme immediately afterwards races it.
        val repository = PreferencesRepositoryImpl(context)

        val userPalette = QingThemeConfig().palette.let { default ->
            QingSeedPalette.entries.first { it != default }
        }
        repository.setThemeConfig(QingThemeConfig(palette = userPalette))

        // Poll until the migration window has certainly passed, then confirm
        // the explicit choice survived both edit orderings.
        repeat(20) {
            assertEquals(userPalette, repository.settings.first().themeConfig.palette)
            delay(50L)
        }
        assertEquals(userPalette, repository.settings.first().themeConfig.palette)
    }

    @Test
    fun `settings flow emits defaults on DataStore IOException and rethrows non-IO failures`() = runBlocking {
        val ioFailingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("corrupt disk read") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("disk write failed")
        }
        val ioRepo = PreferencesRepositoryImpl(ioFailingDataStore)
        assertEquals(UserGallerySettings(), ioRepo.settings.first())

        val illegalStateDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IllegalStateException("unexpected failure") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IllegalStateException("unexpected failure")
        }
        val stateRepo = PreferencesRepositoryImpl(illegalStateDataStore)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { stateRepo.settings.first() }
        }
        Unit
    }

    @Test
    fun `corrupted preferences pb file resets cleanly via corruption handler`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val corruptFile = File(context.cacheDir, "corrupt_qing_prefs_${System.nanoTime()}.preferences_pb")
        try {
            corruptFile.writeBytes(byteArrayOf(0xFF.toByte(), 0x00, 0x7F, 0x12, 0x34))
            val dataStore = PreferenceDataStoreFactory.create(
                corruptionHandler = qingPreferencesCorruptionHandler(),
                produceFile = { corruptFile },
            )
            val repository = PreferencesRepositoryImpl(dataStore)
            val settings = repository.settings.first()
            assertEquals(UserGallerySettings(), settings)
        } finally {
            corruptFile.delete()
        }
    }
}
