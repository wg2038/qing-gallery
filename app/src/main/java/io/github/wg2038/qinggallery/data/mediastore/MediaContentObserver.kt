package io.github.wg2038.qinggallery.data.mediastore

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce

/**
 * Observes external MediaStore image and video content URIs and emits debounced change signals.
 */
class MediaContentObserver(
    private val contentResolver: ContentResolver,
) {
    @OptIn(FlowPreview::class)
    fun observeChanges(debounceMillis: Long = 450L): Flow<Unit> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                trySend(Unit)
            }
        }

        try {
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer,
            )
            contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                observer,
            )
        } catch (_: Throwable) {
        }

        awaitClose {
            try {
                contentResolver.unregisterContentObserver(observer)
            } catch (_: Throwable) {
            }
        }
    }.debounce(debounceMillis)
}
