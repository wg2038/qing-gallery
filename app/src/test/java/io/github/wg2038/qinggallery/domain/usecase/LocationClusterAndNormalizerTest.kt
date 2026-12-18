package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LocationClusterAndNormalizerTest {

    @Test
    fun `iso6709 parser handles common video location strings`() {
        val hangzhou = Iso6709LocationParser.parse("+30.2741+120.1551/")
        assertEquals(30.2741 to 120.1551, hangzhou)

        val sydneyWithAlt = Iso6709LocationParser.parse("-33.8688+151.2093+42.5/")
        assertEquals(-33.8688 to 151.2093, sydneyWithAlt)

        assertNull(Iso6709LocationParser.parse("+0.0000+0.0000/"))
        assertNull(Iso6709LocationParser.parse("+95.0+10.0/"))
        assertNull(Iso6709LocationParser.parse("invalid"))
        assertNull(Iso6709LocationParser.parse(null))
    }

    @Test
    fun `normalizer deduplicates components case-insensitively and computes grid bucket`() {
        val label = LocationNormalizer.formatComponents(
            locality = "北京市",
            subLocality = "朝阳区",
            adminArea = "北京市",
            countryName = "中国",
        )
        assertEquals("北京市", label)
        assertEquals("北京市", LocationNormalizer.extractCityTitle(label))
        assertNull(LocationNormalizer.extractSecondaryRegion(label))

        assertEquals("3027:12016", LocationNormalizer.coordinateBucketKey(30.2741, 120.1551))
    }

    @Test
    fun `normalizer keeps city and province and drops romanized suffixes`() {
        val label = LocationNormalizer.formatComponents(
            locality = "Dong Guan Shi",
            subLocality = null,
            adminArea = "Guang Dong Sheng",
            countryName = "China",
        )
        assertEquals("Dongguan · Guangdong", label)
        assertEquals("Dongguan", LocationNormalizer.extractCityTitle(label))
        assertEquals("Guangdong", LocationNormalizer.extractSecondaryRegion(label))
    }

    @Test
    fun `normalizer strips english province suffix and normalizes casing`() {
        assertEquals(
            "Yunfu · Guangdong",
            LocationNormalizer.formatComponents(
                locality = "Yunfu",
                subLocality = null,
                adminArea = "Guangdong Province",
                countryName = "China",
            ),
        )
        assertEquals(
            "Yunfu · Guangdong",
            LocationNormalizer.formatComponents(
                locality = "yunfu",
                subLocality = null,
                adminArea = "guangdong",
                countryName = "China",
            ),
        )
        assertEquals("Yunfu", LocationNormalizer.extractCityTitle("yunfu · Guangdong Province"))
        assertEquals("Guangdong", LocationNormalizer.extractSecondaryRegion("Yunfu · Guangdong Province"))
        assertEquals(
            "Yunfu, Guangdong",
            LocationNormalizer.formatForDisplay("Yunfu · Guangdong Province", Locale.US),
        )
        assertEquals(
            "New York",
            LocationNormalizer.extractCityTitle("New York · New York Province"),
        )
    }

    @Test
    fun `normalizer keeps the country only when the city stands alone outside china`() {
        assertEquals(
            "Tokyo · Japan",
            LocationNormalizer.formatComponents(
                locality = "Tokyo",
                subLocality = null,
                adminArea = "Tokyo",
                countryName = "Japan",
            ),
        )
        assertEquals(
            "New York · United States",
            LocationNormalizer.formatComponents(
                locality = "New York",
                subLocality = null,
                adminArea = "New York",
                countryName = "United States",
            ),
        )
        assertEquals(
            "Guangdong",
            LocationNormalizer.formatComponents(
                locality = null,
                subLocality = null,
                adminArea = "Guang Dong Sheng",
                countryName = "China",
            ),
        )
    }

    @Test
    fun `display drops the province for chinese and keeps both for latin locales`() {
        val label = "Dongguan · Guangdong"
        assertEquals("Dongguan", LocationNormalizer.formatForDisplay(label, Locale.SIMPLIFIED_CHINESE))
        assertEquals("Dongguan", LocationNormalizer.formatForDisplay(label, Locale.TRADITIONAL_CHINESE))
        assertEquals("Dongguan, Guangdong", LocationNormalizer.formatForDisplay(label, Locale.US))
        assertEquals("Dongguan, Guangdong", LocationNormalizer.formatForDisplay(label, Locale.UK))

        val nativeLabel = "东莞 · 广东"
        assertEquals("东莞", LocationNormalizer.formatForDisplay(nativeLabel, Locale.SIMPLIFIED_CHINESE))
        assertEquals("东莞, 广东", LocationNormalizer.formatForDisplay(nativeLabel, Locale.US))
        assertNull(LocationNormalizer.formatForDisplay(null, Locale.US))
    }

    @Test
    fun `language match decides which stored labels survive a language switch`() {
        assertTrue(LocationNormalizer.matchesLanguage("东莞 · 广东", Locale.SIMPLIFIED_CHINESE))
        assertTrue(!LocationNormalizer.matchesLanguage("东莞 · 广东", Locale.US))
        assertTrue(LocationNormalizer.matchesLanguage("Dongguan · Guangdong", Locale.US))
        assertTrue(!LocationNormalizer.matchesLanguage("Dongguan · Guangdong", Locale.SIMPLIFIED_CHINESE))
        assertTrue(!LocationNormalizer.matchesLanguage(null, Locale.SIMPLIFIED_CHINESE))
        // Kanji place names are legitimate Japanese labels, not Chinese ones:
        // they must match a Japanese locale instead of being re-geocoded forever.
        assertTrue(LocationNormalizer.matchesLanguage("東京都 · 日本", Locale.JAPANESE))
        assertTrue(LocationNormalizer.matchesLanguage("東京都 · 日本", Locale.forLanguageTag("ja-JP")))
        assertTrue(LocationNormalizer.matchesLanguage("Tokyo · Japan", Locale.JAPANESE))
        assertTrue(!LocationNormalizer.matchesLanguage("東京都 · 日本", Locale.US))
    }

    @Test
    fun `persisted locationLocale prevents endless re-geocoding of overseas latin names in chinese`() {
        assertEquals("zh-Hans", LocationNormalizer.localeTag(Locale.SIMPLIFIED_CHINESE))
        assertEquals("zh-Hant", LocationNormalizer.localeTag(Locale.TRADITIONAL_CHINESE))
        assertEquals("en", LocationNormalizer.localeTag(Locale.US))
        assertEquals("ja", LocationNormalizer.localeTag(Locale.JAPAN))

        // Overseas Latin place name resolved under Simplified Chinese must match zh-Hans.
        assertTrue(
            LocationNormalizer.matchesLanguage(
                locationLabel = "Champs-Élysées · Paris",
                locale = Locale.SIMPLIFIED_CHINESE,
                locationLocale = "zh-Hans",
            ),
        )
        // Switching to English or Traditional Chinese invalidates the stored zh-Hans locale tag.
        assertTrue(
            !LocationNormalizer.matchesLanguage(
                locationLabel = "Champs-Élysées · Paris",
                locale = Locale.US,
                locationLocale = "zh-Hans",
            ),
        )
        assertTrue(
            !LocationNormalizer.matchesLanguage(
                locationLabel = "Champs-Élysées · Paris",
                locale = Locale.TRADITIONAL_CHINESE,
                locationLocale = "zh-Hans",
            ),
        )
    }

    @Test
    fun `han detection drives the chinese geocoder retry`() {
        assertTrue(LocationNormalizer.hasHanCharacters("东莞市"))
        assertTrue(LocationNormalizer.hasHanCharacters("Dongguan · 广东"))
        assertTrue(!LocationNormalizer.hasHanCharacters("Dongguan · Guangdong"))
        assertTrue(!LocationNormalizer.hasHanCharacters(null))
    }

    @Test
    fun `resolvePlaceKey and filterByPlaceKey isolate city and coordinate groups accurately`() {
        val westLake = sampleMedia(id = 1, lat = 30.242, lon = 120.148, label = "杭州市 · 西湖区 · 中国")
        val binjiang = sampleMedia(id = 2, lat = 30.208, lon = 120.212, label = "杭州市 · 滨江区 · 中国")
        val tokyo = sampleMedia(id = 3, lat = 35.676, lon = 139.650, label = "Tokyo · Japan")
        val offlineGps = sampleMedia(id = 4, lat = 31.230, lon = 121.473, label = null)
        val trashed = sampleMedia(id = 5, lat = 30.242, lon = 120.148, label = "杭州市", trashed = true)

        val all = listOf(westLake, binjiang, tokyo, offlineGps, trashed)
        assertEquals(listOf(1L, 2L), LocationClusterUseCase.filterByPlaceKey(all, "city:杭州市").map { it.id })
        assertEquals(listOf(3L), LocationClusterUseCase.filterByPlaceKey(all, "city:tokyo").map { it.id })

        val coordKey = LocationClusterUseCase.resolvePlaceKey(offlineGps)!!
        assertEquals(listOf(4L), LocationClusterUseCase.filterByPlaceKey(all, coordKey).map { it.id })
        assertNull(LocationClusterUseCase.resolvePlaceKey(trashed))
        assertTrue(LocationClusterUseCase.filterByPlaceKey(all, "").isEmpty())
    }

    @Test
    fun `buildCityPlaces groups resolved cities and preserves un-geocoded offline GPS items`() {
        val p1 = sampleMedia(id = 1, lat = 30.242, lon = 120.148, label = "杭州市 · 西湖区 · 中国", date = 1000L)
        val p2 = sampleMedia(id = 2, lat = 30.208, lon = 120.212, label = "杭州市 · 滨江区 · 中国", date = 2000L)
        val offlineGps = sampleMedia(id = 3, lat = 31.230, lon = 121.473, label = null, date = 1500L)
        val trashed = sampleMedia(id = 4, lat = 30.242, lon = 120.148, label = "杭州市", trashed = true)

        val groups = LocationClusterUseCase.buildCityPlaces(
            items = listOf(p1, p2, offlineGps, trashed),
            coordinateFallbackTitle = "Pinned Coordinates",
        )
        assertEquals(2, groups.size)
        assertEquals(groups.size, LocationClusterUseCase.countDistinctPlaces(listOf(p1, p2, offlineGps, trashed)))
        assertEquals("杭州市", groups[0].cityName)
        assertEquals(2, groups[0].items.size)
        assertEquals(2L, groups[0].coverItem.id)
        assertEquals("Pinned Coordinates", groups[1].cityName)
        assertTrue(groups[1].subtitle!!.contains("31.230"))
    }

    private fun sampleMedia(
        id: Long,
        lat: Double?,
        lon: Double?,
        label: String?,
        date: Long = 1000L,
        trashed: Boolean = false,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        mediaType = MediaType.IMAGE,
        dateTakenMillis = date,
        dateAddedSeconds = date / 1000L,
        dateModifiedSeconds = date / 1000L,
        sizeBytes = 1024L,
        width = 4000,
        height = 3000,
        durationMillis = 0L,
        bucketId = 1L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isFavorite = false,
        isTrashed = trashed,
        latitude = lat,
        longitude = lon,
        locationLabel = label,
    )

    @Test
    fun `buildCityPlaces computes circular mean longitude across the antimeridian`() {
        val east = sampleMedia(id = 1, lat = -16.5, lon = 179.0, label = "Taveuni · Fiji", date = 1000L)
        val west = sampleMedia(id = 2, lat = -16.5, lon = -179.0, label = "Taveuni · Fiji", date = 2000L)

        val symmetric = LocationClusterUseCase.buildCityPlaces(
            items = listOf(east, west),
            coordinateFallbackTitle = "Pinned Coordinates",
        )
        assertEquals(1, symmetric.size)
        val symLon = symmetric.first().centerLon!!
        assertEquals(180.0, kotlin.math.abs(symLon), 1e-6)

        val east2 = sampleMedia(id = 3, lat = -16.5, lon = 179.5, label = "Fiji", date = 1000L)
        val west2 = sampleMedia(id = 4, lat = -16.5, lon = -178.5, label = "Fiji", date = 2000L)
        val shifted = LocationClusterUseCase.buildCityPlaces(
            items = listOf(east2, west2),
            coordinateFallbackTitle = "Pinned Coordinates",
        )
        assertEquals(-179.5, shifted.first().centerLon!!, 1e-3)
    }

}
