package io.github.wg2038.qinggallery.core.permission

import android.Manifest
import android.os.Build
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPermissionEvaluatorTest {

    @Test
    fun `android 13 requests images, video, and media location permissions`() {
        val required = MediaPermissionEvaluator.requiredPermissionsForSdk(Build.VERSION_CODES.TIRAMISU)
        assertArrayEquals(
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            ),
            required,
        )
    }

    @Test
    fun `android 14 plus includes partial user selected and media location permissions`() {
        val required = MediaPermissionEvaluator.requiredPermissionsForSdk(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assertArrayEquals(
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            ),
            required,
        )
    }

    @Test
    fun `evaluate returns PARTIAL when only visual user selected is granted`() {
        val snapshot = MediaPermissionEvaluator.fromGrantResults(
            results = mapOf(
                Manifest.permission.READ_MEDIA_IMAGES to false,
                Manifest.permission.READ_MEDIA_VIDEO to false,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED to true,
            ),
            sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        )

        assertEquals(MediaAccessLevel.PARTIAL, snapshot.accessLevel)
        assertTrue(snapshot.canBrowseLibrary)
    }

    @Test
    fun `evaluate returns FULL when images and video are granted even if user selected flag is true`() {
        val level = MediaPermissionEvaluator.evaluate(
            hasImages = true,
            hasVideo = true,
            hasPartialSelected = true,
        )
        assertEquals(MediaAccessLevel.FULL, level)
    }

    @Test
    fun `evaluate returns PARTIAL for a single media type grant so ungranted type is hidden not deleted`() {
        val imagesOnlyWithPartialFlag = MediaPermissionSnapshot(
            hasImages = true,
            hasVideo = false,
            hasPartialSelected = true,
        )
        assertEquals(MediaAccessLevel.PARTIAL, imagesOnlyWithPartialFlag.accessLevel)
        assertTrue(imagesOnlyWithPartialFlag.canBrowseLibrary)

        val videoOnlyWithPartialFlag = MediaPermissionSnapshot(
            hasImages = false,
            hasVideo = true,
            hasPartialSelected = true,
        )
        assertEquals(MediaAccessLevel.PARTIAL, videoOnlyWithPartialFlag.accessLevel)
        assertTrue(videoOnlyWithPartialFlag.canBrowseLibrary)

        val imagesOnlyAndroid13 = MediaPermissionSnapshot(
            hasImages = true,
            hasVideo = false,
            hasPartialSelected = false,
        )
        assertEquals(MediaAccessLevel.PARTIAL, imagesOnlyAndroid13.accessLevel)
        assertTrue(imagesOnlyAndroid13.canBrowseLibrary)

        val videoOnlyAndroid13 = MediaPermissionSnapshot(
            hasImages = false,
            hasVideo = true,
            hasPartialSelected = false,
        )
        assertEquals(MediaAccessLevel.PARTIAL, videoOnlyAndroid13.accessLevel)
        assertTrue(videoOnlyAndroid13.canBrowseLibrary)
    }

    @Test
    fun `evaluate returns DENIED when all permissions are false`() {
        val snapshot = MediaPermissionSnapshot(
            hasImages = false,
            hasVideo = false,
            hasPartialSelected = false,
        )
        assertEquals(MediaAccessLevel.DENIED, snapshot.accessLevel)
        assertFalse(snapshot.canBrowseLibrary)
    }
}
