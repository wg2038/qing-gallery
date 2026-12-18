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

    /** Android 14+ partial access (`READ_MEDIA_VISUAL_USER_SELECTED`) or single-media-type access (only images or only video). */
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
     * Note: Only when both [READ_MEDIA_IMAGES] and [READ_MEDIA_VIDEO] are granted is the
     * effective level [FULL]. A single-media-type grant (only images or only video) or
     * Android 14+ [READ_MEDIA_VISUAL_USER_SELECTED] returns [PARTIAL] so incremental sync
     * hides ungranted rows instead of permanently deleting their local metadata.
     */
    fun evaluate(
        hasImages: Boolean,
        hasVideo: Boolean,
        hasPartialSelected: Boolean,
    ): MediaAccessLevel = when {
        hasImages && hasVideo -> MediaAccessLevel.FULL
        hasImages || hasVideo || hasPartialSelected -> MediaAccessLevel.PARTIAL
        else -> MediaAccessLevel.DENIED
    }

    /**
     * Returns the runtime permissions array required for requesting gallery access on [sdkInt].
     *
     * Includes [Manifest.permission.ACCESS_MEDIA_LOCATION] so Android 13+ (same `READ_MEDIA_VISUAL`
     * permission group) grants original GPS EXIF access alongside photos/videos in one prompt.
     */
    @SuppressLint("InlinedApi")
    fun requiredPermissionsForSdk(sdkInt: Int): Array<String> =
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
        } else {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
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
