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

        assertEquals("Developer", enContext.getString(R.string.about_developer_label))
        assertEquals("开发者", zhCnContext.getString(R.string.about_developer_label))
        assertEquals("開發者", zhTwContext.getString(R.string.about_developer_label))
        assertEquals("Releases & Open Source", enContext.getString(R.string.about_section_delivery))
        assertEquals("版本与开源", zhCnContext.getString(R.string.about_section_delivery))
        assertEquals("版本與開源", zhTwContext.getString(R.string.about_section_delivery))

        assertEquals("On-device AI indexing", enContext.getString(R.string.settings_local_ai_toggle))
        assertEquals("本地 AI 索引", zhCnContext.getString(R.string.settings_local_ai_toggle))
        assertEquals("本機 AI 索引", zhTwContext.getString(R.string.settings_local_ai_toggle))
        assertEquals("Chinese OCR & face clustering", enContext.getString(R.string.settings_local_ai_subtitle))
        assertEquals("中文 OCR 与人脸聚类", zhCnContext.getString(R.string.settings_local_ai_subtitle))
        assertEquals("中文 OCR 與人臉分群", zhTwContext.getString(R.string.settings_local_ai_subtitle))
        assertEquals("Scan now", enContext.getString(R.string.settings_ai_scan_action))
        assertEquals("立即扫描", zhCnContext.getString(R.string.settings_ai_scan_action))
        assertEquals("立即掃描", zhTwContext.getString(R.string.settings_ai_scan_action))
        assertEquals("Rescan", enContext.getString(R.string.settings_rescan_action))
        assertEquals("重新扫描", zhCnContext.getString(R.string.settings_rescan_action))
        assertEquals("重新掃描", zhTwContext.getString(R.string.settings_rescan_action))

        assertNotNull(ContextCompat.getDrawable(baseContext, R.drawable.ic_github))
        assertNotNull(ContextCompat.getDrawable(baseContext, R.drawable.ic_x_social))
    }

    @Test
    fun `language tag parser and system locale matcher resolve simplified, traditional, and english fallback`() {
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.fromLanguageTag(null))
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.fromLanguageTag(""))
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.fromLanguageTag("ja-JP"))
        assertEquals(QingAppLanguage.SIMPLIFIED_CHINESE, QingAppLanguage.fromLanguageTag("zh-CN"))
        assertEquals(QingAppLanguage.SIMPLIFIED_CHINESE, QingAppLanguage.fromLanguageTag("zh-Hans-CN"))
        assertEquals(QingAppLanguage.SIMPLIFIED_CHINESE, QingAppLanguage.fromLanguageTag("zh"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-Hant-TW"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh_TW"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-HK"))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.fromLanguageTag("zh-MO"))
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.fromLanguageTag("en-US"))

        val baseContext = ApplicationProvider.getApplicationContext<android.app.Application>()
        fun contextForLocale(locale: Locale) = baseContext.createConfigurationContext(
            Configuration(baseContext.resources.configuration).apply { setLocale(locale) },
        )

        assertEquals(QingAppLanguage.SIMPLIFIED_CHINESE, QingAppLanguage.current(contextForLocale(Locale.SIMPLIFIED_CHINESE)))
        assertEquals(QingAppLanguage.TRADITIONAL_CHINESE, QingAppLanguage.current(contextForLocale(Locale.forLanguageTag("zh-Hant-TW"))))
        assertEquals(QingAppLanguage.ENGLISH, QingAppLanguage.current(contextForLocale(Locale.JAPANESE)))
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
