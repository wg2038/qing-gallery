package io.github.wg2038.qinggallery.core.permission

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Represents the user's current local media access tier on Android 13+ (API 33+) and Android 14+ (API 34+).
 */
enum class MediaAccessLevel {
    /** Neither full library nor user-selected partial media access has been granted yet. */
    DENIED,

    /** Android 14+ partial access (`READ_MEDIA_VISUAL_USER_SELECTED`) is active without full access. */
    PARTIAL,

    /** Full access to device images and videos (`READ_MEDIA_IMAGES` and `READ_MEDIA_VIDEO`). */
    FULL,
}

/**
 * Snapshot of media permission grants evaluated cleanly from system flags.
 */
data class MediaPermissionSnapshot(
    val hasImages: Boolean,
    val hasVideo: Boolean,
    val hasPartialSelected: Boolean,
) {
    val accessLevel: MediaAccessLevel
        get() = MediaPermissionEvaluator.evaluate(
            hasImages = hasImages,
            hasVideo = hasVideo,
            hasPartialSelected = hasPartialSelected,
        )

    val canBrowseLibrary: Boolean
        get() = accessLevel != MediaAccessLevel.DENIED
}

/**
 * Pure permission evaluation logic isolated from Android Context for unit testing.
 */
object MediaPermissionEvaluator {

    /**
     * Evaluates the effective [MediaAccessLevel] on Android 13+.
     *
     * Note: On Android 14+, if the user grants partial access, [READ_MEDIA_VISUAL_USER_SELECTED]
     * is granted while [READ_MEDIA_IMAGES] and [READ_MEDIA_VIDEO] remain denied.
     * If at least images or videos are fully granted, we consider the gallery browsable at [FULL]
     * level when both are granted (or if user explicitly granted images/video).
     */
    fun evaluate(
        hasImages: Boolean,
        hasVideo: Boolean,
        hasPartialSelected: Boolean,
    ): MediaAccessLevel = when {
        hasImages && hasVideo -> MediaAccessLevel.FULL
        hasPartialSelected -> MediaAccessLevel.PARTIAL
        hasImages || hasVideo -> MediaAccessLevel.FULL
        else -> MediaAccessLevel.DENIED
    }

    /**
     * Returns the runtime permissions array required for requesting gallery access on [sdkInt].
     */
    @SuppressLint("InlinedApi")
    fun requiredPermissionsForSdk(sdkInt: Int): Array<String> =
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
        } else {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
        }

    /**
     * Evaluates a runtime permission grant map returned by ActivityResultContracts.
     */
    @SuppressLint("InlinedApi")
    fun fromGrantResults(
        results: Map<String, Boolean>,
        sdkInt: Int,
    ): MediaPermissionSnapshot {
        val hasImages = results[Manifest.permission.READ_MEDIA_IMAGES] == true
        val hasVideo = results[Manifest.permission.READ_MEDIA_VIDEO] == true
        val hasPartial = sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            results[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        return MediaPermissionSnapshot(
            hasImages = hasImages,
            hasVideo = hasVideo,
            hasPartialSelected = hasPartial,
        )
    }
}

/**
 * Checks current system media permission state directly from [Context].
 */
object MediaPermissionChecker {

    fun requiredPermissions(): Array<String> =
        MediaPermissionEvaluator.requiredPermissionsForSdk(Build.VERSION.SDK_INT)

    fun hasMediaLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_MEDIA_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun readSnapshot(context: Context): MediaPermissionSnapshot {
        val hasImages = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_IMAGES,
        ) == PackageManager.PERMISSION_GRANTED
        val hasVideo = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO,
        ) == PackageManager.PERMISSION_GRANTED
        val hasPartial = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED

        return MediaPermissionSnapshot(
            hasImages = hasImages,
            hasVideo = hasVideo,
            hasPartialSelected = hasPartial,
        )
    }
}
