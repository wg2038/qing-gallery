package io.github.wg2038.qinggallery.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Script conversion runs on `android.icu`, so these assertions need the Robolectric runtime.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocationLabelScriptTest {

    @Test
    fun `labels are converted into the script the app is showing`() {
        assertTrue(LocationLabelScript.normalize("东莞 · 广东", Locale.TRADITIONAL_CHINESE).contains("東莞"))
        assertTrue(LocationLabelScript.normalize("東莞 · 廣東", Locale.SIMPLIFIED_CHINESE).contains("东莞"))
        assertEquals("Dongguan", LocationLabelScript.normalize("Dongguan", Locale.TRADITIONAL_CHINESE))
    }

    @Test
    fun `script mismatch marks a stored label as stale`() {
        assertFalse(LocationNormalizer.matchesLanguage("東莞 · 廣東", Locale.SIMPLIFIED_CHINESE))
        assertTrue(LocationNormalizer.matchesLanguage("東莞 · 廣東", Locale.TRADITIONAL_CHINESE))
        assertFalse(LocationNormalizer.matchesLanguage("东莞 · 广东", Locale.TRADITIONAL_CHINESE))
        assertTrue(LocationNormalizer.matchesLanguage("东莞 · 广东", Locale.SIMPLIFIED_CHINESE))
    }

    @Test
    fun `traditional locales are detected and asked in traditional chinese`() {
        assertTrue(LocationLabelScript.isTraditional(Locale.TRADITIONAL_CHINESE))
        assertTrue(LocationLabelScript.isTraditional(Locale.forLanguageTag("zh-HK")))
        assertFalse(LocationLabelScript.isTraditional(Locale.SIMPLIFIED_CHINESE))
        assertEquals(
            Locale.TRADITIONAL_CHINESE,
            LocationLabelScript.chineseGeocoderLocale(Locale.forLanguageTag("zh-Hant-TW")),
        )
        assertEquals(
            Locale.SIMPLIFIED_CHINESE,
            LocationLabelScript.chineseGeocoderLocale(Locale.SIMPLIFIED_CHINESE),
        )
    }

    @Test
    fun `traditional display keeps the city name in traditional script`() {
        val label = "東莞 · 廣東"
        assertEquals(
            "東莞",
            LocationNormalizer.formatForDisplay(label, Locale.TRADITIONAL_CHINESE),
        )
        assertEquals(
            "東莞, 廣東",
            LocationNormalizer.formatForDisplay(label, Locale.US),
        )
    }
}
