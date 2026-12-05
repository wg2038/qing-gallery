package io.github.wg2038.qinggallery.ui.navigation

import android.content.res.Configuration
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.request.Options
import coil3.toUri
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.data.media.HttpUrlCoilFetcher
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.settings.QingAppLanguage
import io.github.wg2038.qinggallery.ui.shell.QingMainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingRouteAndNavTabTest {

    @Test
    fun `primary navigation exposes Photos, Albums, and Tools in order`() {
        assertEquals(
            listOf(QingMainTab.PHOTOS, QingMainTab.ALBUMS, QingMainTab.TOOLS),
            QingMainTab.entries,
        )
    }

    @Test
    fun `secondary and viewer route builders format parameters properly`() {
        assertEquals("search", QingRoute.SEARCH)
        assertEquals("about", QingRoute.ABOUT)
        assertEquals("update_log", QingRoute.UPDATE_LOG)
        assertEquals("viewer/42?scope=timeline", QingRoute.viewer(42L, "timeline"))
        assertEquals(
            "collection/BUCKET/9?title=Travel%202026",
            QingRoute.collectionDetail(CollectionTarget.BUCKET, 9L, "Travel 2026"),
        )
    }

    @Test
    fun `trilingual resources and developer social drawables resolve properly`() {
        val baseContext = ApplicationProvider.getApplicationContext<android.app.Application>()

        fun contextForLocale(locale: Locale) = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply { setLocale(locale) },
        )

        val enContext = contextForLocale(Locale.ENGLISH)
        val zhCnContext = contextForLocale(Locale.SIMPLIFIED_CHINESE)
        val zhTwContext = contextForLocale(Locale.forLanguageTag("zh-Hant-TW"))
        val zhHkContext = contextForLocale(Locale.forLanguageTag("zh-HK"))

        assertEquals("Qing Gallery", enContext.getString(R.string.app_name))
        assertEquals("晴相册", zhCnContext.getString(R.string.app_name))
        assertEquals("晴相簿", zhTwContext.getString(R.string.app_name))
        assertEquals("晴相簿", zhHkContext.getString(R.string.app_name))

        assertEquals("Qing Gallery", enContext.getString(R.string.brand_name_en))
        assertEquals("Qing Gallery", zhCnContext.getString(R.string.brand_name_en))
        assertEquals("Qing Gallery", zhTwContext.getString(R.string.brand_name_en))

        assertNotNull(ContextCompat.getDrawable(baseContext, R.drawable.ic_github))
        assertNotNull(ContextCompat.getDrawable(baseContext, R.drawable.ic_x_social))
    }

    @Test
    fun `language tag parser maps system, simplified, traditional, and english`() {
        assertEquals(QingAppLanguage.SYSTEM, QingAppLanguage.fromLanguageTag(null))
        assertEquals(QingAppLanguage.SYSTEM, QingAppLanguage.fromLanguageTag(""))
        assertEquals(QingAppLanguage.SIMPLIFIED_CHINESE, QingAppLanguage.fromLanguageTag("zh-CN"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-Hant-TW"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-TW"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-HK"))
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.fromLanguageTag("en-US"))
    }

    @Test
    fun `http coil fetcher accepts https urls and skips content uris`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val loader = ImageLoader(context)
        val options = Options(context)
        val factory = HttpUrlCoilFetcher.Factory()

        assertNotNull(factory.create("https://github.com/wg2038.png".toUri(), options, loader))
        assertNull(factory.create("content://media/external/images/media/1".toUri(), options, loader))
    }
}
