package io.github.wg2038.qinggallery.data.mediastore

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.os.TransactionTooLargeException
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

    /**
     * Maximum URI count passed to a single `MediaStore.create*Request` call so the
     * resulting Binder transaction stays well below Android's 1 MB IPC buffer limit.
     */
    const val MAX_SYSTEM_WRITE_BATCH_SIZE: Int = 400

    /**
     * Maximum URI count packed into a single share chooser (`EXTRA_STREAM` + `ClipData`)
     * so `startActivity` cannot fail with `TransactionTooLargeException`.
     */
    const val MAX_SHARE_BATCH_SIZE: Int = 200

    fun canManageMedia(context: Context): Boolean =
        runCatching { MediaStore.canManageMedia(context) }.getOrDefault(false)

    /**
     * On Android 11+ a plain update/delete only matches non-trashed rows, so
     * operating on an already-trashed item (untrash, permanent delete, or
     * favorito changes made from the Trash screen) would silently affect 0
     * rows. `MATCH_INCLUDE` makes trashed rows addressable again; live rows
     * are matched exactly as before.
     */
    internal fun matchTrashedArgs(): Bundle =
        Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }

    /**
     * Like [matchTrashedArgs], but restricts deletes to rows that are still
     * trashed (`MATCH_ONLY`). Used by trash retention cleanup so an item that
     * was restored outside the app is never permanently deleted by mistake.
     */
    internal fun matchTrashedOnlyArgs(): Bundle =
        Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
        }

    fun tryDirectTrash(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): Boolean =
        uris.isNotEmpty() && tryDirectTrashFailedUris(context, uris, isTrashed).isEmpty()

    /**
     * Directly trashes/restores [uris], returning only the URIs that could not
     * be written directly (all of them when MANAGE_MEDIA is ungranted). Callers
     * must hand exactly this failed subset to [createTrashIntentSender]:
     * re-submitting an already-trashed URI to the system confirmation can
     * throw IllegalArgumentException.
     */
    fun tryDirectTrashFailedUris(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): List<Uri> {
        if (uris.isEmpty()) return emptyList()
        if (!canManageMedia(context)) return uris
        return tryDirectUpdateFlagFailedUris(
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
    ): Boolean =
        uris.isNotEmpty() && tryDirectFavoriteFailedUris(context, uris, isFavorite).isEmpty()

    /** Failed-subset variant of [tryDirectFavorite]; see [tryDirectTrashFailedUris]. */
    fun tryDirectFavoriteFailedUris(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): List<Uri> {
        if (uris.isEmpty()) return emptyList()
        if (!canManageMedia(context)) return uris
        return tryDirectUpdateFlagFailedUris(
            resolver = context.contentResolver,
            uris = uris,
            column = MediaStore.MediaColumns.IS_FAVORITE,
            value = if (isFavorite) 1 else 0,
        )
    }

    fun tryDirectDelete(
        context: Context,
        uris: List<Uri>,
    ): Boolean =
        uris.isNotEmpty() && tryDirectDeleteFailedUris(context, uris).isEmpty()

    /** Failed-subset variant of [tryDirectDelete]; see [tryDirectTrashFailedUris]. */
    fun tryDirectDeleteFailedUris(
        context: Context,
        uris: List<Uri>,
    ): List<Uri> {
        if (uris.isEmpty()) return emptyList()
        if (!canManageMedia(context)) return uris
        return tryDirectDeleteRowsFailedUris(context.contentResolver, uris)
    }

    internal fun tryDirectUpdateFlag(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
        column: String,
        value: Int,
    ): Boolean =
        uris.isNotEmpty() &&
            tryDirectUpdateFlagFailedUris(resolver, uris, column, value).isEmpty()

    internal fun tryDirectUpdateFlagFailedUris(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
        column: String,
        value: Int,
    ): List<Uri> {
        if (uris.isEmpty()) return emptyList()
        val values = ContentValues().apply { put(column, value) }
        // Attempt every item: `all {}` short-circuited at the first failure and
        // left the remaining items untouched even when they would have succeeded
        // directly. Writes that did land are reconciled into the local index by
        // the MediaStore content observer even if the caller falls back to the
        // system confirmation for the rest.
        val failedUris = mutableListOf<Uri>()
        for (uri in uris) {
            val succeeded = runCatching {
                resolver.update(uri, values, matchTrashedArgs()) > 0
            }.getOrDefault(false)
            if (!succeeded) failedUris += uri
        }
        return failedUris
    }

    internal fun tryDirectDeleteRows(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
    ): Boolean =
        uris.isNotEmpty() && tryDirectDeleteRowsFailedUris(resolver, uris).isEmpty()

    internal fun tryDirectDeleteRowsFailedUris(
        resolver: android.content.ContentResolver,
        uris: List<Uri>,
    ): List<Uri> {
        if (uris.isEmpty()) return emptyList()
        val failedUris = mutableListOf<Uri>()
        for (uri in uris) {
            val succeeded = runCatching {
                resolver.delete(uri, matchTrashedArgs()) > 0
            }.getOrDefault(false)
            if (!succeeded) failedUris += uri
        }
        return failedUris
    }

    fun createTrashIntentSender(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return runCatching {
            MediaStore.createTrashRequest(context.contentResolver, uris, isTrashed).intentSender
        }.getOrNull()
    }

    fun createDeleteIntentSender(
        context: Context,
        uris: List<Uri>,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return runCatching {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        }.getOrNull()
    }

    fun createFavoriteIntentSender(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): IntentSender? {
        if (uris.isEmpty()) return null
        return runCatching {
            MediaStore.createFavoriteRequest(context.contentResolver, uris, isFavorite).intentSender
        }.getOrNull()
    }

    /**
     * Builds the system share chooser for [items], or for [overrideUris] when given
     * (EXIF-stripped `FileProvider` URIs from share preparation).
     *
     * The chooser is kept slim on purpose: a `null` title (no bulky header) and
     * no `ClipData` on the outer `ACTION_CHOOSER` intent, so the sharesheet gets
     * no preview payload from the wrapper. Note `createChooser` copies the
     * target's `ClipData` (and grant flags) onto the wrapper, so the returned
     * chooser's `ClipData` is cleared explicitly below. The inner share intent
     * deliberately keeps its `ClipData` plus `FLAG_GRANT_READ_URI_PERMISSION`: URI grants are derived
     * from `ClipData`, not `EXTRA_STREAM`, so dropping it would break read access
     * for the target app — above all for app-private `FileProvider` URIs produced
     * when "strip EXIF on share" is on (`SecurityException` in the target) — while
     * plain MediaStore URIs stay readable either way.
     *
     * [chooserTitle] is retained for call-site compatibility but deliberately
     * unused; the sharesheet is always created title-less.
     */
    fun createShareChooserIntent(
        items: List<MediaItem>,
        chooserTitle: CharSequence,
        overrideUris: List<Uri>? = null,
    ): Intent? {
        if (items.isEmpty()) return null

        // Fail closed when callers provide an override URI list that does not match items 1:1.
        val uris = if (overrideUris != null) {
            if (overrideUris.size != items.size) return null
            overrideUris
        } else {
            items.map { it.contentUri.toUri() }
        }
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

        // null title: no EXTRA_TITLE on the outer chooser. createChooser copies
        // the target's ClipData onto the wrapper (to grant the resolver access),
        // which is what feeds sharesheet previews — clear it so the outer
        // ACTION_CHOOSER carries no preview payload. Only the inner shareIntent
        // above keeps ClipData for URI-grant propagation to the target app.
        return Intent.createChooser(shareIntent, null).apply { clipData = null }
    }

    /**
     * Launches a share chooser [Intent] defensively, catching missing target handlers and
     * Binder IPC overflows (`TransactionTooLargeException` or wrapped `RuntimeException`).
     * Returns `true` if `startActivity` succeeded, or `false` on failure.
     */
    fun launchShareChooserSafely(context: Context, chooserIntent: Intent): Boolean =
        try {
            context.startActivity(chooserIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: TransactionTooLargeException) {
            false
        } catch (_: RuntimeException) {
            false
        }
}

internal interface SystemMediaWriteGateway {
    fun canManageMedia(context: Context): Boolean
    fun tryDirectTrashFailedUris(context: Context, uris: List<Uri>, isTrashed: Boolean): List<Uri>
    fun tryDirectFavoriteFailedUris(context: Context, uris: List<Uri>, isFavorite: Boolean): List<Uri>
    fun tryDirectDeleteFailedUris(context: Context, uris: List<Uri>): List<Uri>
    fun createTrashIntentSender(context: Context, uris: List<Uri>, isTrashed: Boolean): IntentSender?
    fun createFavoriteIntentSender(context: Context, uris: List<Uri>, isFavorite: Boolean): IntentSender?
    fun createDeleteIntentSender(context: Context, uris: List<Uri>): IntentSender?
}

internal object DefaultSystemMediaWriteGateway : SystemMediaWriteGateway {
    override fun canManageMedia(context: Context): Boolean =
        SystemMediaRequests.canManageMedia(context)

    override fun tryDirectTrashFailedUris(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): List<Uri> = SystemMediaRequests.tryDirectTrashFailedUris(context, uris, isTrashed)

    override fun tryDirectFavoriteFailedUris(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): List<Uri> = SystemMediaRequests.tryDirectFavoriteFailedUris(context, uris, isFavorite)

    override fun tryDirectDeleteFailedUris(
        context: Context,
        uris: List<Uri>,
    ): List<Uri> = SystemMediaRequests.tryDirectDeleteFailedUris(context, uris)

    override fun createTrashIntentSender(
        context: Context,
        uris: List<Uri>,
        isTrashed: Boolean,
    ): IntentSender? = SystemMediaRequests.createTrashIntentSender(context, uris, isTrashed)

    override fun createFavoriteIntentSender(
        context: Context,
        uris: List<Uri>,
        isFavorite: Boolean,
    ): IntentSender? = SystemMediaRequests.createFavoriteIntentSender(context, uris, isFavorite)

    override fun createDeleteIntentSender(
        context: Context,
        uris: List<Uri>,
    ): IntentSender? = SystemMediaRequests.createDeleteIntentSender(context, uris)
}

internal suspend fun resolveConfirmedWriteItems(
    batchItems: List<MediaItem>,
    targetIds: List<Long>,
    fallbackPool: List<MediaItem>,
    fetchByIds: suspend (List<Long>) -> List<MediaItem>,
): List<MediaItem> {
    if (targetIds.isEmpty()) return emptyList()
    val byId = LinkedHashMap<Long, MediaItem>(batchItems.size + fallbackPool.size)
    for (item in fallbackPool) byId[item.id] = item
    for (item in batchItems) byId[item.id] = item
    val missingIds = targetIds.filter { it !in byId }
    if (missingIds.isNotEmpty()) {
        for (item in fetchByIds(missingIds)) {
            byId[item.id] = item
        }
    }
    return targetIds.mapNotNull { byId[it] }
}
