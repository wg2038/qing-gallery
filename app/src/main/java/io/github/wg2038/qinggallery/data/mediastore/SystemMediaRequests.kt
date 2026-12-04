package io.github.wg2038.qinggallery.data.mediastore

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

/**
 * System-standard MediaStore write request and share builders for Android 13+ (API 33+).
 * Avoids broad `MANAGE_EXTERNAL_STORAGE` by delegating destructive/mutation actions to Android OS prompts.
 */
object SystemMediaRequests {

    fun createTrashIntentSender(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return MediaStore.createTrashRequest(context.contentResolver, uris, isTrashed).intentSender
    }

    fun createDeleteIntentSender(
        context: Context,
        uris: List<Uri>,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
    }

    fun createFavoriteIntentSender(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return MediaStore.createFavoriteRequest(context.contentResolver, uris, isFavorite).intentSender
    }

    fun createShareChooserIntent(
        items: List<MediaItem>,
        chooserTitle: CharSequence,
        overrideUris: List<Uri>? = null,
    ): Intent? {
        if (items.isEmpty()) return null

        val uris = overrideUris?.takeIf { it.size == items.size } ?: items.map { it.contentUri.toUri() }
        val hasVideo = items.any { it.mediaType == MediaType.VIDEO }
        val hasImage = items.any { it.mediaType == MediaType.IMAGE }
        val commonMimeType = when {
            items.size == 1 -> items.first().mimeType
            hasVideo && hasImage -> "*/*"
            hasVideo -> "video/*"
            else -> "image/*"
        }

        val shareIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = commonMimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = ClipData.newRawUri(items.first().displayName, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                val clip = ClipData.newRawUri(items.first().displayName, uris.first()).apply {
                    for (i in 1 until uris.size) {
                        addItem(ClipData.Item(uris[i]))
                    }
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        return Intent.createChooser(shareIntent, chooserTitle)
    }
}
