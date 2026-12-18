package io.github.wg2038.qinggallery.data.mediastore

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MediaStoreScannerTest {

    private fun registerProvider(
        context: Application,
        authority: String,
        queryCount: MutableList<Int>,
        onQuery: (Bundle?) -> Cursor,
    ) {
        val provider = object : ContentProvider() {
            override fun onCreate(): Boolean = true
            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                selection: String?,
                selectionArgs: Array<out String>?,
                sortOrder: String?,
            ): Cursor? = null

            override fun query(
                uri: Uri,
                projection: Array<out String>?,
                queryArgs: Bundle?,
                cancellationSignal: CancellationSignal?,
            ): Cursor? {
                queryCount += 1
                return onQuery(queryArgs)
            }

            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
            override fun update(
                uri: Uri,
                values: ContentValues?,
                selection: String?,
                selectionArgs: Array<out String>?,
            ): Int = 0
        }
        provider.attachInfo(
            context,
            ProviderInfo().apply {
                this.authority = authority
                packageName = context.packageName
                name = "FakeScannerProvider"
            },
        )
        ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    private fun stampCursor(): MatrixCursor {
        val cursor = MatrixCursor(MediaStoreScanner.STAMP_PROJECTION)
        cursor.addRow(arrayOf<Any>(1L, 100L, 0, 1, 42L))
        cursor.addRow(arrayOf<Any>(2L, 200L, 1, 0, 43L))
        return cursor
    }

    @Test
    fun `scanStamps reads trashed rows through the MATCH_INCLUDE query`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        val matchArgs = mutableListOf<Int>()
        registerProvider(context, "media", queryCount) { args ->
            matchArgs += args?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED, -1) ?: -2
            stampCursor()
        }

        val stamps = MediaStoreScanner(context.contentResolver).scanStamps()

        assertNotNull(stamps)
        assertEquals(2, stamps!!.size)
        assertTrue(stamps[0].isTrashed)
        assertEquals(42L, stamps[0].generationModified)
        assertEquals(43L, stamps[1].generationModified)
        assertEquals(1, queryCount.size)
        assertEquals(MediaStore.MATCH_INCLUDE, matchArgs.single())
    }

    private fun itemCursor(
        id: Long = 7L,
        displayName: String = "IMG_7.jpg",
        mimeType: String = "image/jpeg",
        mediaType: Int = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE,
        width: Int = 1_080,
        height: Int = 1_920,
        orientation: Int = 0,
        duration: Long = 0L,
        isTrashed: Int = 0,
        dateExpires: Long = 0L,
        generationModified: Long = 77L,
    ): MatrixCursor {
        val cursor = MatrixCursor(MediaStoreScanner.PROJECTION)
        cursor.addRow(
            arrayOf<Any>(
                id, displayName, mimeType, mediaType,
                1_000L, 900L, 950L, 2_048L, width, height, orientation, duration, 11L,
                "Camera", "DCIM/Camera/", 0, isTrashed, dateExpires, generationModified,
            ),
        )
        return cursor
    }

    @Test
    fun `scanItems hydrates rows for the requested ids`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        registerProvider(context, "media", queryCount) { itemCursor() }

        val items = MediaStoreScanner(context.contentResolver).scanItems(listOf(7L))

        assertNotNull(items)
        assertEquals(listOf(7L), items!!.map { it.id })
        assertEquals(1_080, items[0].width)
        assertEquals(1_920, items[0].height)
        assertNull(items[0].trashedAtMillis)
        assertEquals(77L, items[0].generationModified)
        assertEquals(1, queryCount.size)
    }

    @Test
    fun `scanItems derives trashedAtMillis from DATE_EXPIRES for trashed rows`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        val trashedAtSeconds = 1_700_000_000L
        val dateExpiresSeconds = trashedAtSeconds + 30L * 86_400L
        registerProvider(context, "media", queryCount) {
            MatrixCursor(MediaStoreScanner.PROJECTION).apply {
                addRow(
                    arrayOf<Any>(
                        20L, "TRASHED_EXP.jpg", "image/jpeg", MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE,
                        1_000L, 900L, 950L, 2_048L, 1_080, 1_920, 0, 0L, 11L,
                        "Camera", "DCIM/Camera/", 0, 1, dateExpiresSeconds, 10L,
                    ),
                )
                addRow(
                    arrayOf<Any>(
                        21L, "TRASHED_NO_EXP.jpg", "image/jpeg", MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE,
                        1_000L, 900L, 950L, 2_048L, 1_080, 1_920, 0, 0L, 11L,
                        "Camera", "DCIM/Camera/", 0, 1, 0L, 11L,
                    ),
                )
            }
        }

        val items = MediaStoreScanner(context.contentResolver).scanItems(listOf(20L, 21L))!!
        assertEquals(2, items.size)
        assertEquals(trashedAtSeconds * 1000L, items[0].trashedAtMillis)
        assertNull(items[1].trashedAtMillis)
    }

    @Test
    fun `scanItems swaps width and height for 90 and 270 degree rotated media`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        registerProvider(context, "media", queryCount) {
            MatrixCursor(MediaStoreScanner.PROJECTION).apply {
                addRow(
                    arrayOf<Any>(
                        10L, "VID_90.mp4", "video/mp4", MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                        1_000L, 900L, 950L, 4_096L, 3_840, 2_160, 90, 5_000L, 11L,
                        "Camera", "DCIM/Camera/", 0, 0, 0L, 1L,
                    ),
                )
                addRow(
                    arrayOf<Any>(
                        11L, "VID_270.mp4", "video/mp4", MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                        1_000L, 900L, 950L, 4_096L, 3_840, 2_160, 270, 5_000L, 11L,
                        "Camera", "DCIM/Camera/", 0, 0, 0L, 2L,
                    ),
                )
                addRow(
                    arrayOf<Any>(
                        12L, "VID_180.mp4", "video/mp4", MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                        1_000L, 900L, 950L, 4_096L, 3_840, 2_160, 180, 5_000L, 11L,
                        "Camera", "DCIM/Camera/", 0, 0, 0L, 3L,
                    ),
                )
            }
        }

        val items = MediaStoreScanner(context.contentResolver).scanItems(listOf(10L, 11L, 12L))!!
        assertEquals(3, items.size)
        assertEquals(2_160 to 3_840, items[0].width to items[0].height)
        assertEquals(2_160 to 3_840, items[1].width to items[1].height)
        assertEquals(3_840 to 2_160, items[2].width to items[2].height)
    }

    @Test
    fun `scanItems returns null when a hydration chunk query fails`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        registerProvider(context, "media", queryCount) {
            // First chunk succeeds (empty), a later chunk failing must abort the
            // whole hydration instead of returning a partial list.
            if (queryCount.size == 1) {
                MatrixCursor(MediaStoreScanner.PROJECTION)
            } else {
                throw SecurityException("transient provider failure")
            }
        }
        val ids = (1L..(MediaStoreScanner.ID_CHUNK_SIZE + 1L)).toList()

        val items = MediaStoreScanner(context.contentResolver).scanItems(ids)

        assertNull(items)
        assertEquals(2, queryCount.size)
    }

    @Test
    fun `transient trashed-query failure aborts the scan instead of diffing a partial list`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val queryCount = mutableListOf<Int>()
        registerProvider(context, "media", queryCount) { args ->
            if (args?.containsKey(MediaStore.QUERY_ARG_MATCH_TRASHED) == true) {
                throw SecurityException("transient provider failure")
            }
            // A plain fallback answer must never be reached on Android 11+:
            // it excludes trashed rows and looks like a deletion diff.
            stampCursor()
        }

        val stamps = MediaStoreScanner(context.contentResolver).scanStamps()

        assertNull(stamps)
        assertEquals(1, queryCount.size)
    }
}
