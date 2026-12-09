package io.github.wg2038.qinggallery.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
}
