package io.github.wg2038.qinggallery.data.mediastore

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.TransactionTooLargeException
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SystemMediaRequestsTest {

    @Test
    fun `matchTrashedOnlyArgs uses MATCH_ONLY while matchTrashedArgs keeps MATCH_INCLUDE`() {
        assertEquals(
            MediaStore.MATCH_ONLY,
            SystemMediaRequests.matchTrashedOnlyArgs()
                .getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1),
        )
        assertEquals(
            MediaStore.MATCH_INCLUDE,
            SystemMediaRequests.matchTrashedArgs()
                .getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1),
        )
    }

    @Test
    fun `direct write helpers return false when MANAGE_MEDIA is ungranted`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val sampleUri = "content://media/external/images/media/101".toUri()

        assertFalse(SystemMediaRequests.tryDirectTrash(context, listOf(sampleUri), isTrashed = true))
        assertFalse(SystemMediaRequests.tryDirectFavorite(context, listOf(sampleUri), isFavorite = true))
        assertFalse(SystemMediaRequests.tryDirectDelete(context, listOf(sampleUri)))
        // Without MANAGE_MEDIA every URI is in the failed subset for the fallback prompt.
        assertEquals(
            listOf(sampleUri),
            SystemMediaRequests.tryDirectTrashFailedUris(context, listOf(sampleUri), isTrashed = true),
        )
        assertEquals(
            listOf(sampleUri),
            SystemMediaRequests.tryDirectFavoriteFailedUris(context, listOf(sampleUri), isFavorite = true),
        )
        assertEquals(
            listOf(sampleUri),
            SystemMediaRequests.tryDirectDeleteFailedUris(context, listOf(sampleUri)),
        )
    }

    @Test
    fun `direct update and delete helpers return false on SecurityException and true when all succeed`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val okUri = "content://test.qing.media/items/1".toUri()
        val throwingUri = "content://test.qing.media/items/fail".toUri()
        val recordedColumns = mutableListOf<Pair<String, Int>>()

        val fakeProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null

            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int {
                if (uri == throwingUri) throw SecurityException("denied")
                if (values?.containsKey(MediaStore.MediaColumns.IS_TRASHED) == true) {
                    recordedColumns += MediaStore.MediaColumns.IS_TRASHED to
                        values.getAsInteger(MediaStore.MediaColumns.IS_TRASHED)
                }
                if (values?.containsKey(MediaStore.MediaColumns.IS_FAVORITE) == true) {
                    recordedColumns += MediaStore.MediaColumns.IS_FAVORITE to
                        values.getAsInteger(MediaStore.MediaColumns.IS_FAVORITE)
                }
                return 1
            }

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
                if (uri == throwingUri) throw SecurityException("denied")
                return 1
            }
        }
        fakeProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "test.qing.media"
                packageName = context.packageName
                name = "FakeMediaProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("test.qing.media", fakeProvider)

        assertTrue(
            SystemMediaRequests.tryDirectUpdateFlag(
                resolver = context.contentResolver,
                uris = listOf(okUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 1,
            ),
        )
        assertTrue(
            SystemMediaRequests.tryDirectUpdateFlag(
                resolver = context.contentResolver,
                uris = listOf(okUri),
                column = MediaStore.MediaColumns.IS_FAVORITE,
                value = 1,
            ),
        )
        assertEquals(
            listOf(
                MediaStore.MediaColumns.IS_TRASHED to 1,
                MediaStore.MediaColumns.IS_FAVORITE to 1,
            ),
            recordedColumns,
        )

        assertFalse(
            SystemMediaRequests.tryDirectUpdateFlag(
                resolver = context.contentResolver,
                uris = listOf(okUri, throwingUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 1,
            ),
        )
        assertTrue(SystemMediaRequests.tryDirectDeleteRows(context.contentResolver, listOf(okUri)))
        assertFalse(SystemMediaRequests.tryDirectDeleteRows(context.contentResolver, listOf(okUri, throwingUri)))
    }

    @Test
    fun `direct helpers attempt every uri even after an earlier failure`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val okUri = "content://test.qing.media_all/items/1".toUri()
        val throwingUri = "content://test.qing.media_all/items/fail".toUri()
        val recordedUpdates = mutableListOf<Uri>()
        val recordedDeletes = mutableListOf<Uri>()

        val fakeProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int {
                if (uri == throwingUri) throw SecurityException("denied")
                recordedUpdates += uri
                return 1
            }

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
                if (uri == throwingUri) throw SecurityException("denied")
                recordedDeletes += uri
                return 1
            }
        }
        fakeProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "test.qing.media_all"
                packageName = context.packageName
                name = "FakeMediaAllProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("test.qing.media_all", fakeProvider)

        // The failing uri comes first: later uris must still be attempted.
        assertFalse(
            SystemMediaRequests.tryDirectUpdateFlag(
                resolver = context.contentResolver,
                uris = listOf(throwingUri, okUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 1,
            ),
        )
        assertEquals(listOf(okUri), recordedUpdates)

        assertFalse(
            SystemMediaRequests.tryDirectDeleteRows(
                resolver = context.contentResolver,
                uris = listOf(throwingUri, okUri),
            ),
        )
        assertEquals(listOf(okUri), recordedDeletes)
    }

    @Test
    fun `direct helpers return only the failed uri subset for the system fallback`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val okUri = "content://test.qing.media_failed/items/1".toUri()
        val throwingUri = "content://test.qing.media_failed/items/fail".toUri()
        val zeroUri = "content://test.qing.media_failed/items/zero".toUri()

        val fakeProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = when (uri) {
                throwingUri -> throw SecurityException("denied")
                zeroUri -> 0
                else -> 1
            }

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
                when (uri) {
                    throwingUri -> throw SecurityException("denied")
                    zeroUri -> 0
                    else -> 1
                }
        }
        fakeProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "test.qing.media_failed"
                packageName = context.packageName
                name = "FakeMediaFailedProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("test.qing.media_failed", fakeProvider)

        val resolver = context.contentResolver
        assertEquals(
            listOf(throwingUri, zeroUri),
            SystemMediaRequests.tryDirectUpdateFlagFailedUris(
                resolver = resolver,
                uris = listOf(okUri, throwingUri, zeroUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 1,
            ),
        )
        assertEquals(
            emptyList<Uri>(),
            SystemMediaRequests.tryDirectUpdateFlagFailedUris(
                resolver = resolver,
                uris = listOf(okUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 1,
            ),
        )
        assertEquals(
            listOf(throwingUri, zeroUri),
            SystemMediaRequests.tryDirectDeleteRowsFailedUris(
                resolver,
                listOf(okUri, throwingUri, zeroUri),
            ),
        )
        assertEquals(emptyList<Uri>(), SystemMediaRequests.tryDirectDeleteRowsFailedUris(resolver, listOf(okUri)))
        // Boolean wrappers keep their original all-succeeded semantics.
        assertTrue(SystemMediaRequests.tryDirectDeleteRows(resolver, listOf(okUri)))
        assertFalse(SystemMediaRequests.tryDirectDeleteRows(resolver, listOf(okUri, throwingUri)))
        assertNull(SystemMediaRequests.createDeleteIntentSender(context, emptyList()))
    }

    @Test
    fun `direct writes pass MATCH_INCLUDE so trashed rows are addressable on Android 11+`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val okUri = "content://test.qing.media_trashargs/items/1".toUri()
        var updateMatchArg: Int? = null
        var deleteMatchArg: Int? = null

        val fakeProvider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(uri: Uri, values: ContentValues?, extras: Bundle?): Int {
                updateMatchArg = extras?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1)
                return 1
            }

            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun delete(uri: Uri, extras: Bundle?): Int {
                deleteMatchArg = extras?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1)
                return 1
            }
        }
        fakeProvider.attachInfo(
            context,
            ProviderInfo().apply {
                authority = "test.qing.media_trashargs"
                packageName = context.packageName
                name = "FakeMediaTrashArgsProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal("test.qing.media_trashargs", fakeProvider)

        assertTrue(
            SystemMediaRequests.tryDirectUpdateFlag(
                resolver = context.contentResolver,
                uris = listOf(okUri),
                column = MediaStore.MediaColumns.IS_TRASHED,
                value = 0,
            ),
        )
        assertEquals(MediaStore.MATCH_INCLUDE, updateMatchArg)

        assertTrue(SystemMediaRequests.tryDirectDeleteRows(context.contentResolver, listOf(okUri)))
        assertEquals(MediaStore.MATCH_INCLUDE, deleteMatchArg)
    }

    @Test
    fun `batch size constants stay safely below Binder transaction limits`() {
        assertEquals(400, SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE)
        assertEquals(200, SystemMediaRequests.MAX_SHARE_BATCH_SIZE)
    }

    @Test
    fun `launchShareChooserSafely returns true on success and false on launch exceptions`() {
        val baseContext = ApplicationProvider.getApplicationContext<Application>()
        val chooserIntent = Intent(Intent.ACTION_CHOOSER)
        var capturedIntent: Intent? = null

        val okContext = object : ContextWrapper(baseContext) {
            override fun startActivity(intent: Intent?) {
                capturedIntent = intent
            }
        }
        assertTrue(SystemMediaRequests.launchShareChooserSafely(okContext, chooserIntent))
        assertEquals(chooserIntent, capturedIntent)

        val notFoundContext = object : ContextWrapper(baseContext) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("no share target")
            }
        }
        assertFalse(SystemMediaRequests.launchShareChooserSafely(notFoundContext, chooserIntent))

        val tooLargeContext = object : ContextWrapper(baseContext) {
            override fun startActivity(intent: Intent?) {
                throw TransactionTooLargeException("binder buffer overflow")
            }
        }
        assertFalse(SystemMediaRequests.launchShareChooserSafely(tooLargeContext, chooserIntent))

        val wrappedRuntimeContext = object : ContextWrapper(baseContext) {
            override fun startActivity(intent: Intent?) {
                throw RuntimeException(TransactionTooLargeException("wrapped overflow"))
            }
        }
        assertFalse(SystemMediaRequests.launchShareChooserSafely(wrappedRuntimeContext, chooserIntent))
    }

    private fun shareMediaItem(
        id: Long,
        contentUri: String,
        displayName: String,
        mimeType: String,
        mediaType: MediaType,
    ): MediaItem = MediaItem(
        id = id,
        contentUri = contentUri,
        displayName = displayName,
        mimeType = mimeType,
        mediaType = mediaType,
        dateTakenMillis = 0L,
        dateAddedSeconds = 0L,
        dateModifiedSeconds = 0L,
        sizeBytes = 0L,
        width = 0,
        height = 0,
        durationMillis = 0L,
        bucketId = 0L,
        bucketName = "",
        relativePath = "",
        isFavorite = false,
        isTrashed = false,
    )

    @Test
    fun `share chooser is titleless and outer intent carries no preview clipdata`() {
        val item = shareMediaItem(
            id = 1L,
            contentUri = "content://media/external/images/media/101",
            displayName = "photo.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
        )

        // Even with a title supplied, the slim chooser must drop it entirely.
        val chooser = SystemMediaRequests.createShareChooserIntent(
            items = listOf(item),
            chooserTitle = "Share media",
        )
        assertNotNull(chooser)
        chooser!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertFalse(chooser.hasExtra(Intent.EXTRA_TITLE))
        assertNull(chooser.getCharSequenceExtra(Intent.EXTRA_TITLE))
        // No preview ClipData is handed to the outer ACTION_CHOOSER wrapper.
        assertNull(chooser.clipData)

        val inner = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(inner)
        inner!!
        assertEquals(Intent.ACTION_SEND, inner.action)
        assertEquals("image/jpeg", inner.type)
        assertEquals(item.contentUri.toUri(), inner.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        // The inner intent keeps the read grant (and its ClipData carrier), which
        // is what lets the target app open the URI through the chooser at all.
        assertTrue(inner.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(inner.clipData)
        assertEquals(item.contentUri.toUri(), inner.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun `share chooser keeps grant and clipdata for fileprovider override uris`() {
        val image = shareMediaItem(
            id = 1L,
            contentUri = "content://media/external/images/media/101",
            displayName = "photo.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
        )
        val video = shareMediaItem(
            id = 2L,
            contentUri = "content://media/external/video/media/202",
            displayName = "clip.mp4",
            mimeType = "video/mp4",
            mediaType = MediaType.VIDEO,
        )
        // EXIF-stripped copies live behind the app-private FileProvider: the
        // target app can only read them if the grant propagates through the
        // chooser via the inner intent's ClipData + FLAG_GRANT_READ_URI_PERMISSION.
        val strippedUris = listOf(
            "content://io.github.wg2038.qinggallery.fileprovider/cache/share/photo.jpg".toUri(),
            "content://io.github.wg2038.qinggallery.fileprovider/cache/share/clip.mp4".toUri(),
        )

        val chooser = SystemMediaRequests.createShareChooserIntent(
            items = listOf(image, video),
            chooserTitle = "Share media",
            overrideUris = strippedUris,
        )
        assertNotNull(chooser)
        chooser!!
        assertFalse(chooser.hasExtra(Intent.EXTRA_TITLE))
        assertNull(chooser.clipData)

        val inner = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(inner)
        inner!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, inner.action)
        assertEquals("*/*", inner.type)
        assertEquals(
            strippedUris,
            inner.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java),
        )
        assertTrue(inner.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(inner.clipData)
        assertEquals(strippedUris.size, inner.clipData!!.itemCount)
        assertEquals(strippedUris[0], inner.clipData!!.getItemAt(0).uri)
        assertEquals(strippedUris[1], inner.clipData!!.getItemAt(1).uri)
    }

    @Test
    fun `share chooser returns null for empty items and ignores mismatched overrides`() {
        assertNull(
            SystemMediaRequests.createShareChooserIntent(
                items = emptyList(),
                chooserTitle = "Share media",
            ),
        )

        val item = shareMediaItem(
            id = 1L,
            contentUri = "content://media/external/images/media/101",
            displayName = "photo.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
        )
        val chooser = SystemMediaRequests.createShareChooserIntent(
            items = listOf(item),
            chooserTitle = "Share media",
            overrideUris = listOf(
                "content://io.github.wg2038.qinggallery.fileprovider/cache/share/a.jpg".toUri(),
                "content://io.github.wg2038.qinggallery.fileprovider/cache/share/b.jpg".toUri(),
            ),
        )
        assertNotNull(chooser)
        val inner = chooser!!.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        assertNotNull(inner)
        // Size mismatch falls back to the item's own MediaStore URI.
        assertEquals(item.contentUri.toUri(), inner!!.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
    }
}
