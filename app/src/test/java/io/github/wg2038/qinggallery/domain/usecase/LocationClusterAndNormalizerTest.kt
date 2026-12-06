package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertEquals("北京市 · 朝阳区 · 中国", label)
        assertEquals("北京市", LocationNormalizer.extractCityTitle(label))
        assertEquals("朝阳区 · 中国", LocationNormalizer.extractSecondaryRegion(label))

        assertEquals("3027:12016", LocationNormalizer.coordinateBucketKey(30.2741, 120.1551))
    }

    @Test
    fun `clusterForZoom merges nearby points on macro zoom and splits on street zoom`() {
        val westLake = sampleMedia(id = 1, lat = 30.242, lon = 120.148, label = "杭州市 · 西湖区 · 中国")
        val binjiang = sampleMedia(id = 2, lat = 30.208, lon = 120.212, label = "杭州市 · 滨江区 · 中国")
        val tokyo = sampleMedia(id = 3, lat = 35.676, lon = 139.650, label = "Tokyo · Japan")

        val worldClusters = LocationClusterUseCase.clusterForZoom(
            items = listOf(westLake, binjiang, tokyo),
            zoomLevel = 4.0,
        )
        assertEquals(2, worldClusters.size)
        val hzCluster = worldClusters.first { it.items.size == 2 }
        assertEquals("杭州市", hzCluster.label)

        val streetClusters = LocationClusterUseCase.clusterForZoom(
            items = listOf(westLake, binjiang, tokyo),
            zoomLevel = 16.0,
        )
        assertEquals(3, streetClusters.size)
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
}
