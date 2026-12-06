package io.github.wg2038.qinggallery.data.mediastore

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.core.net.toUri
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType

/**
 * MediaStore write/manage helpers for Android 13+ (API 33+):
 * supports silent `MANAGE_MEDIA` direct writes (called strictly off the main thread) with
 * seamless fallback to OS confirmation `IntentSender` prompts when ungranted or denied.
 */
object SystemMediaRequests {

    fun canManageMedia(context: Context): Boolean =
        runCatching { MediaStore.canManageMedia(context) }.getOrDefault(false)

    fun createManageMediaSettingsIntent(context: Context): Intent = Intent(
        android.provider.Settings.ACTION_REQUEST_MANAGE_MEDIA,
        "package:${context.packageName}".toUri(),
    )

    fun launchManageMediaSettings(context: Context) {
        runCatching {
            context.startActivity(createManageMediaSettingsIntent(context))
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri(),
                    ),
                )
            }
        }
    }

    fun tryDirectTrash(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): Boolean {
        if (uris.isEmpty() || !canManageMedia(context)) return false
        return tryDirectUpdateFlag(
            resolver = context.contentResolver,
            uris = uris,
            column = MediaStore.MediaColumns.IS_TRASHED,
            value = if (isTrashed) 1 else 0,
        )
    }

    fun tryDirectFavorite(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): Boolean {
        if (uris.isEmpty() || !canManageMedia(context)) return false
        return tryDirectUpdateFlag(
            resolver = context.contentResolver,
            uris = uris,
            column = MediaStore.MediaColumns.IS_FAVORITE,
            value = if (isFavorite) 1 else 0,
        )
    }

    fun tryDirectDelete(
        context: Context,
        uris: List<Uri>,
    ): Boolean {
        if (uris.isEmpty() || !canManageMedia(context)) return false
        return tryDirectDeleteRows(context.contentResolver, uris)
    }

    internal fun tryDirectUpdateFlag(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
        column: String,
        value: Int,
    ): Boolean {
        if (uris.isEmpty()) return false
        val values = ContentValues().apply { put(column, value) }
        return uris.all { uri ->
            runCatching {
                resolver.update(uri, values, null as Bundle?) > 0
            }.getOrDefault(false)
        }
    }

    internal fun tryDirectDeleteRows(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
    ): Boolean {
        if (uris.isEmpty()) return false
        return uris.all { uri ->
            runCatching {
                resolver.delete(uri, null, null) > 0
            }.getOrDefault(false)
        }
    }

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
