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
        cursor.addRow(arrayOf<Any>(1L, 100L, 0, 1))
        cursor.addRow(arrayOf<Any>(2L, 200L, 1, 0))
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
        assertEquals(1, queryCount.size)
        assertEquals(MediaStore.MATCH_INCLUDE, matchArgs.single())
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
