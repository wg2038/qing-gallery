package io.github.wg2038.qinggallery.domain.usecase

import android.icu.text.Transliterator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps stored place names in the script the app is currently showing.
 *
 * The system geocoder answers in whichever Chinese script it prefers, so a Traditional Chinese
 * device could end up with a mix of 东莞市 and 東莞市 for the same city — and because the Places
 * grouping keys off the stored label, that mixture also split one city into two cards.
 */
object LocationLabelScript {

    internal const val MAX_CACHE_ENTRIES = 2048

    private val hansToHant: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Hans-Hant") }.getOrNull()
    }
    private val hantToHans: Transliterator? by lazy {
        runCatching { Transliterator.getInstance("Hant-Hans") }.getOrNull()
    }
    private val hansToHantCache = ConcurrentHashMap<String, String>()
    private val hantToHansCache = ConcurrentHashMap<String, String>()

    fun isChinese(locale: Locale): Boolean = locale.language.equals("zh", ignoreCase = true)

    fun isTraditional(locale: Locale): Boolean {
        val tag = locale.toLanguageTag().lowercase(Locale.ROOT)
        return tag.contains("hant") ||
            tag.startsWith("zh-tw") ||
            tag.startsWith("zh-hk") ||
            tag.startsWith("zh-mo")
    }

    /** The Chinese locale the geocoder should be asked in, matching the app's script. */
    fun chineseGeocoderLocale(locale: Locale): Locale =
        if (isTraditional(locale)) Locale.TRADITIONAL_CHINESE else Locale.SIMPLIFIED_CHINESE

    /** Converts Chinese text into the script [locale] uses; other languages pass through. */
    fun normalize(text: String, locale: Locale): String {
        if (text.isEmpty() || !isChinese(locale)) return text
        if (!text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }) return text
        val traditional = isTraditional(locale)
        val cache = if (traditional) hansToHantCache else hantToHansCache
        cache[text]?.let { return it }
        val transliterator = if (traditional) hansToHant else hantToHans
        val converted = runCatching { transliterator?.transliterate(text) ?: text }.getOrDefault(text)
        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.clear()
        }
        cache[text] = converted
        return converted
    }

    /** True when [text] already uses the script [locale] expects. */
    fun isCompatible(text: String, locale: Locale): Boolean = normalize(text, locale) == text

    internal fun clearCacheForTest() {
        hansToHantCache.clear()
        hantToHansCache.clear()
    }

    internal fun cacheSizeForTest(traditional: Boolean): Int =
        if (traditional) hansToHantCache.size else hantToHansCache.size
}
