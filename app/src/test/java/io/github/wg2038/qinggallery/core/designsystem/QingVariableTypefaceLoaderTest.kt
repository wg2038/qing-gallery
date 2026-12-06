package io.github.wg2038.qinggallery.core.designsystem

import android.app.Application
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.designsystem.theme.GoogleSansFlexFontFamily
import io.github.wg2038.qinggallery.core.designsystem.theme.QingVariableFont
import io.github.wg2038.qinggallery.core.designsystem.theme.QingVariableTypefaceLoader
import io.github.wg2038.qinggallery.core.designsystem.theme.prewarmPrimaryFonts
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QingVariableTypefaceLoaderTest {

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        QingVariableTypefaceLoader.clearCacheForTest()
    }

    @After
    fun tearDown() {
        QingVariableTypefaceLoader.clearCacheForTest()
    }

    @Test
    fun `awaitLoad caches resolved typeface across repeated lookups`() = runBlocking {
        val listFamily = GoogleSansFlexFontFamily as FontListFontFamily
        val regularFont = listFamily.fonts.first() as QingVariableFont

        val first = QingVariableTypefaceLoader.awaitLoad(context, regularFont)
        val second = QingVariableTypefaceLoader.awaitLoad(context, regularFont)

        assertNotNull(first)
        assertSame(first, second)
        assertEquals(1, QingVariableTypefaceLoader.cachedCountForTest())
        assertSame(first, QingVariableTypefaceLoader.getCachedForTest(regularFont))
    }

    @Test
    fun `prewarmPrimaryFonts caches weights 400, 500, and 600`() = runBlocking {
        prewarmPrimaryFonts(context)

        assertEquals(3, QingVariableTypefaceLoader.cachedCountForTest())
    }
}
