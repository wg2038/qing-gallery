package io.github.wg2038.qinggallery.data.media

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MotionPhotoParserCancellationTest {

    class CancellingContentProvider : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null

        override fun getType(uri: Uri): String? = "image/jpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
            throw CancellationException("simulated cancellation during motion extract")
        }
    }

    @Test
    fun `extractPreviewVideoFile rethrows CancellationException and cleans up tempFile immediately`() =
        runTest {
            Robolectric.buildContentProvider(CancellingContentProvider::class.java)
                .create("io.github.wg2038.qinggallery.test.cancelling")

            val context: Application = ApplicationProvider.getApplicationContext()
            val cacheDir = File(context.cacheDir, "motion_preview")
            cacheDir.deleteRecursively()

            val dispatchers = object : DispatcherProvider {
                override val io: CoroutineDispatcher = Dispatchers.Unconfined
                override val default: CoroutineDispatcher = Dispatchers.Unconfined
                override val main: CoroutineDispatcher = Dispatchers.Unconfined
            }
            val parser = MotionPhotoExtractor(context, dispatchers)
            val item = MediaItem(
                id = 777L,
                contentUri = "content://io.github.wg2038.qinggallery.test.cancelling/photo/777",
                displayName = "MVIMG_777.jpg",
                mimeType = "image/jpeg",
                mediaType = MediaType.IMAGE,
                dateTakenMillis = 1_000_000L,
                dateAddedSeconds = 1_000L,
                dateModifiedSeconds = 1_000L,
                sizeBytes = 10_000L,
                width = 1000,
                height = 1000,
                durationMillis = 0L,
                bucketId = 1L,
                bucketName = "Camera",
                relativePath = "DCIM/Camera/",
                isFavorite = false,
                isTrashed = false,
            )
            val info = MotionPhotoInfo(videoOffsetBytes = 100L, videoLengthBytes = 500L)

            try {
                parser.extractPreviewVideoFile(item, info)
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
                // Expected: CancellationException must not be swallowed.
            }

            val leftovers = cacheDir.listFiles().orEmpty()
            assertTrue(
                "Expected no leftover .tmp files after cancellation, found: ${leftovers.map { it.name }}",
                leftovers.none { it.name.endsWith(".tmp") },
            )
        }
}
