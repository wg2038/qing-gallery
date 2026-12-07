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
import io.github.wg2038.qinggallery.ui.shell.computeFloatingNavMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QingRouteAndNavTabTest {

    @Test
    fun `primary navigation exposes Photos and Albums in order`() {
        assertEquals(
            listOf(QingMainTab.PHOTOS, QingMainTab.ALBUMS),
            QingMainTab.entries,
        )
    }

    @Test
    fun `secondary and viewer route builders format parameters properly`() {
        assertEquals("search", QingRoute.SEARCH)
        assertEquals("about", QingRoute.ABOUT)
        assertEquals("licenses", QingRoute.LICENSES)
        assertEquals("update_log", QingRoute.UPDATE_LOG)
        assertEquals("viewer/42?scope=timeline", QingRoute.viewer(42L, "timeline"))
        assertEquals(
            "collection/BUCKET/9?title=Travel%202026",
            QingRoute.collectionDetail(CollectionTarget.BUCKET, 9L, "Travel 2026"),
        )
        assertEquals(
            "collection/PLACE/-1?title=Hangzhou&placeKey=city%3Ahangzhou",
            QingRoute.collectionDetail(
                target = CollectionTarget.PLACE,
                bucketId = -1L,
                title = "Hangzhou",
                placeKey = "city:hangzhou",
            ),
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
        assertEquals("Qing Gallery", zhCnContext.getString(R.string.app_name))
        assertEquals("Qing Gallery", zhTwContext.getString(R.string.app_name))
        assertEquals("Qing Gallery", zhHkContext.getString(R.string.app_name))

        assertEquals("Qing Gallery", enContext.getString(R.string.brand_name_en))
        assertEquals("Qing Gallery", zhCnContext.getString(R.string.brand_name_en))
        assertEquals("Qing Gallery", zhTwContext.getString(R.string.brand_name_en))

        assertEquals("Developer", enContext.getString(R.string.about_developer_label))
        assertEquals("开发者", zhCnContext.getString(R.string.about_developer_label))
        assertEquals("開發者", zhTwContext.getString(R.string.about_developer_label))
        assertEquals("Releases & Open Source", enContext.getString(R.string.about_section_delivery))
        assertEquals("版本与开源", zhCnContext.getString(R.string.about_section_delivery))
        assertEquals("版本與開源", zhTwContext.getString(R.string.about_section_delivery))

        assertEquals("Licenses", enContext.getString(R.string.about_licenses_title))
        assertEquals("开源许可", zhCnContext.getString(R.string.about_licenses_title))
        assertEquals("開源授權", zhTwContext.getString(R.string.about_licenses_title))
        assertEquals("GitHub · LICENSE", enContext.getString(R.string.licenses_view_full_subtitle))

        assertEquals("Move to Trash", enContext.getString(R.string.move_to_trash_title))
        assertEquals("移至回收站", zhCnContext.getString(R.string.move_to_trash_title))
        assertEquals("移至垃圾桶", zhTwContext.getString(R.string.move_to_trash_title))

        assertEquals("Select", enContext.getString(R.string.action_select))
        assertEquals("选择", zhCnContext.getString(R.string.action_select))
        assertEquals("選取", zhTwContext.getString(R.string.action_select))

        assertEquals("More & Privacy", enContext.getString(R.string.albums_more_privacy_title))
        assertEquals("更多与隐私", zhCnContext.getString(R.string.albums_more_privacy_title))
        assertEquals("更多與隱私", zhTwContext.getString(R.string.albums_more_privacy_title))

        assertEquals("Places", enContext.getString(R.string.map_places_title))
        assertEquals("地点", zhCnContext.getString(R.string.map_places_title))
        assertEquals("地點", zhTwContext.getString(R.string.map_places_title))

        assertEquals("Safe Folder", enContext.getString(R.string.vault_title))
        assertEquals("安全文件夹", zhCnContext.getString(R.string.vault_title))
        assertEquals("安全資料夾", zhTwContext.getString(R.string.vault_title))

        assertEquals("Screenshots", enContext.getString(R.string.collection_screenshots))
        assertEquals("截图", zhCnContext.getString(R.string.collection_screenshots))
        assertEquals("截圖", zhTwContext.getString(R.string.collection_screenshots))

        assertEquals("Scan location info", enContext.getString(R.string.map_rescan_locations))
        assertEquals("扫描位置信息", zhCnContext.getString(R.string.map_rescan_locations))
        assertEquals("掃描位置資訊", zhTwContext.getString(R.string.map_rescan_locations))

        assertEquals("GIFs", enContext.getString(R.string.collection_gifs))
        assertEquals("动图", zhCnContext.getString(R.string.collection_gifs))
        assertEquals("動圖", zhTwContext.getString(R.string.collection_gifs))

        assertEquals(
            "12 photos · 3 places",
            enContext.resources.getQuantityString(R.plurals.map_geotagged_summary, 12, 12, 3),
        )
        assertEquals(
            "12 张照片 · 3 个地点",
            zhCnContext.resources.getQuantityString(R.plurals.map_geotagged_summary, 12, 12, 3),
        )
        assertEquals(
            "12 張照片 · 3 個地點",
            zhTwContext.resources.getQuantityString(R.plurals.map_geotagged_summary, 12, 12, 3),
        )

        assertEquals(
            "toolbox_editor?mediaId=42",
            QingToolboxRoute.imageEditor(42L),
        )
        assertEquals(
            "toolbox_video_editor?mediaId=7",
            QingToolboxRoute.videoEditor(7L),
        )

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

    @Test
    fun `floating nav bar preserves full 16dp metrics on wide screens and fits 360dp narrow screens without truncation`() {
        val zhLabelWidths = listOf(28f, 28f)
        val enLabelWidths = listOf(46f, 49f)

        // Wide viewport (e.g. 412dp screen -> 310dp available for nav bar) keeps full 16dp/22dp specs.
        val wideZh = computeFloatingNavMetrics(maxBarWidthDp = 310f, labelWidthsDp = zhLabelWidths)
        assertEquals(16f, wideZh.horizontalPadding.value, 1e-3f)
        assertEquals(22f, wideZh.iconSize.value, 1e-3f)
        assertEquals(6f, wideZh.iconTextSpacing.value, 1e-3f)
        assertEquals(1f, wideZh.labelFontScale, 1e-3f)

        // Narrow 360dp viewport (360 - 28 outer - 64 search - 10 gap = 258dp) fits Chinese & English cleanly.
        val narrowMaxBarWidth = 258f
        val narrowZh = computeFloatingNavMetrics(maxBarWidthDp = narrowMaxBarWidth, labelWidthsDp = zhLabelWidths)
        val zhTotalWidth = 12f + zhLabelWidths.sum() * narrowZh.labelFontScale +
            2 * (narrowZh.horizontalPadding.value * 2f + narrowZh.iconSize.value + narrowZh.iconTextSpacing.value) +
            narrowZh.tabGap.value
        assertTrue(zhTotalWidth <= narrowMaxBarWidth)
        assertEquals(22f, narrowZh.iconSize.value, 1e-3f)
        assertEquals(1f, narrowZh.labelFontScale, 1e-3f)

        val narrowEn = computeFloatingNavMetrics(maxBarWidthDp = narrowMaxBarWidth, labelWidthsDp = enLabelWidths)
        val enTotalWidth = 12f + enLabelWidths.sum() * narrowEn.labelFontScale +
            2 * (narrowEn.horizontalPadding.value * 2f + narrowEn.iconSize.value + narrowEn.iconTextSpacing.value) +
            narrowEn.tabGap.value
        assertTrue(enTotalWidth <= narrowMaxBarWidth)
        assertEquals(16f, narrowEn.horizontalPadding.value, 1e-3f)
        assertEquals(1f, narrowEn.labelFontScale, 1e-3f)
    }
}
