package io.github.wg2038.qinggallery.data.update

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.ui.about.AboutViewModel
import io.github.wg2038.qinggallery.ui.about.UpdateLogIntent
import io.github.wg2038.qinggallery.ui.about.UpdateLogViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AuthorAvatarStoreTest {

    private val testDispatcher = StandardTestDispatcher()

    private fun testDispatchers() = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private fun makeTestPng(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().apply {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, this)
            bmp.recycle()
        }.toByteArray()
    }

    private fun makeTestJpeg(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().apply {
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, this)
            bmp.recycle()
        }.toByteArray()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Application>()
        File(context.filesDir, AuthorAvatarStore.AVATAR_CACHE_DIR_NAME).deleteRecursively()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `ensureLoadedOnce downloads once when missing and skips network when disk file exists`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pngBytes = makeTestPng(0xFF112233.toInt())
        var networkCalls = 0
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrl = "https://github.com/wg2038.png",
            byteFetcher = {
                networkCalls++
                pngBytes
            },
        )

        store.ensureLoadedOnce()
        assertEquals(1, networkCalls)
        val saved = store.state.value.file
        assertNotNull(saved)
        assertTrue(saved!!.exists())
        assertEquals(File(context.filesDir, "about_cache/author_avatar.img"), saved)
        assertArrayEquals(pngBytes, saved.readBytes())
        assertEquals(1L, store.state.value.version)

        // Second call in same store: zero network calls.
        store.ensureLoadedOnce()
        assertEquals(1, networkCalls)
        assertEquals(1L, store.state.value.version)

        // Fresh store instance reading existing disk cache: zero network calls.
        var secondStoreCalls = 0
        val secondStore = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrl = "https://github.com/wg2038.png",
            byteFetcher = {
                secondStoreCalls++
                error("must not call network when cached file exists")
            },
        )
        secondStore.ensureLoadedOnce()
        assertEquals(0, secondStoreCalls)
        assertEquals(saved, secondStore.state.value.file)
        assertEquals(1L, secondStore.state.value.version)
    }

    @Test
    fun `forceRefresh updates file and bumps version on valid image, preserves on failure`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val initialPng = makeTestPng(0xFF00AA55.toInt())
        val updatedJpeg = makeTestJpeg(0xFFFF4400.toInt())
        var nextResult: () -> ByteArray? = { initialPng }

        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrl = "https://github.com/wg2038.png",
            byteFetcher = { nextResult() },
        )

        store.ensureLoadedOnce()
        assertEquals(1L, store.state.value.version)
        assertArrayEquals(initialPng, store.state.value.file!!.readBytes())

        // Valid refresh -> overwrites file and increments version
        nextResult = { updatedJpeg }
        store.forceRefresh()
        assertEquals(2L, store.state.value.version)
        assertArrayEquals(updatedJpeg, store.state.value.file!!.readBytes())

        // Network exception -> silently keeps existing file and version
        nextResult = { throw IOException("offline") }
        store.forceRefresh()
        assertEquals(2L, store.state.value.version)
        assertArrayEquals(updatedJpeg, store.state.value.file!!.readBytes())

        // Invalid HTML payload -> silently keeps existing file and version
        nextResult = { "<html>502 Bad Gateway</html>".toByteArray() }
        store.forceRefresh()
        assertEquals(2L, store.state.value.version)
        assertArrayEquals(updatedJpeg, store.state.value.file!!.readBytes())
    }

    @Test
    fun `CancellationException is propagated rather than swallowed`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrl = "https://github.com/wg2038.png",
            byteFetcher = { throw CancellationException("cancelled") },
        )

        var caughtOnEnsure = false
        try {
            store.ensureLoadedOnce()
        } catch (_: CancellationException) {
            caughtOnEnsure = true
        }
        assertTrue(caughtOnEnsure)

        var caughtOnRefresh = false
        try {
            store.forceRefresh()
        } catch (_: CancellationException) {
            caughtOnRefresh = true
        }
        assertTrue(caughtOnRefresh)
    }

    @Test
    fun `image validation and HTTPS guard reject invalid inputs`() = runTest {
        val validPng = makeTestPng(0xFF224466.toInt())
        val validJpeg = makeTestJpeg(0xFF664422.toInt())
        assertTrue(AuthorAvatarStore.isValidImageBytes(validPng))
        assertTrue(AuthorAvatarStore.isValidImageBytes(validJpeg))
        assertFalse(AuthorAvatarStore.isValidImageBytes(ByteArray(0)))
        assertFalse(AuthorAvatarStore.isValidImageBytes("<!DOCTYPE html>".toByteArray()))
        assertFalse(AuthorAvatarStore.isValidImageBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertFalse(AuthorAvatarStore.isValidImageBytes(ByteArray(AuthorAvatarStore.MAX_AVATAR_BYTES + 1)))

        // Plain HTTP URL must be rejected without connecting.
        assertNull(AuthorAvatarStore.downloadHttpsBytes("http://github.com/wg2038.png", testDispatchers()))
    }

    @Test
    fun `AboutViewModel uses local cache only while UpdateLogViewModel refreshes avatar`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val initialPng = makeTestPng(0xFF123456.toInt())
        val refreshedPng = makeTestPng(0xFF654321.toInt())
        val cacheDir = File(context.filesDir, AuthorAvatarStore.AVATAR_CACHE_DIR_NAME).apply { mkdirs() }
        File(cacheDir, AuthorAvatarStore.AVATAR_FILE_NAME).writeBytes(initialPng)

        var fetchCount = 0
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrl = "https://github.com/wg2038.png",
            byteFetcher = {
                fetchCount++
                refreshedPng
            },
        )
        val fakeChecker = object : UpdateChecker(context, testDispatchers()) {
            override suspend fun checkLatestRelease(currentVersion: String) = UpdateCheckResult(
                release = null,
                matchingAsset = null,
                isUpdateAvailable = false,
            )
            override suspend fun fetchCommits(forceNetwork: Boolean) = CommitsFetchResult(
                commits = emptyList(),
                fromCache = false,
            )
            override suspend fun fetchReleases() = ReleasesFetchResult(
                releases = emptyList(),
                fromCache = false,
            )
        }
        val updateManager = UpdateManager(context, testDispatchers())

        val aboutVm = AboutViewModel(
            updateChecker = fakeChecker,
            updateManager = updateManager,
            authorAvatarStore = store,
        )
        runCurrent()
        assertEquals(0, fetchCount)
        assertNotNull(aboutVm.uiState.value.authorAvatarFile)
        assertEquals(1L, aboutVm.uiState.value.authorAvatarVersion)
        assertArrayEquals(initialPng, aboutVm.uiState.value.authorAvatarFile!!.readBytes())

        // Opening UpdateLog triggers refreshAll() -> forceRefresh() once.
        val updateLogVm = UpdateLogViewModel(
            updateChecker = fakeChecker,
            authorAvatarStore = store,
        )
        runCurrent()
        assertEquals(1, fetchCount)
        assertEquals(2L, aboutVm.uiState.value.authorAvatarVersion)
        assertArrayEquals(refreshedPng, aboutVm.uiState.value.authorAvatarFile!!.readBytes())

        // Explicit RefreshClicked triggers another refreshAll().
        updateLogVm.onIntent(UpdateLogIntent.RefreshClicked)
        runCurrent()
        assertEquals(2, fetchCount)
        assertEquals(3L, aboutVm.uiState.value.authorAvatarVersion)
    }

    @Test
    fun `ensureLoadedOnce falls back to secondary avatar URL when primary fails`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = File(context.filesDir, AuthorAvatarStore.AVATAR_CACHE_DIR_NAME)
        cacheDir.deleteRecursively()

        val validPng = makeTestPng(0xFF336699.toInt())
        val requestedUrls = mutableListOf<String>()
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrls = listOf(
                "https://avatars.githubusercontent.com/wg2038",
                "https://github.com/wg2038.png",
            ),
            byteFetcher = { url ->
                requestedUrls += url
                if (url.contains("avatars.githubusercontent.com")) null else validPng
            },
        )

        store.ensureLoadedOnce()

        assertEquals(
            listOf(
                "https://avatars.githubusercontent.com/wg2038",
                "https://github.com/wg2038.png",
            ),
            requestedUrls,
        )
        assertNotNull(store.state.value.file)
        assertArrayEquals(validPng, store.state.value.file!!.readBytes())
    }

    @Test
    fun `ensureLoadedOnce replaces corrupted cached avatar file`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = File(context.filesDir, AuthorAvatarStore.AVATAR_CACHE_DIR_NAME).apply { mkdirs() }
        File(cacheDir, AuthorAvatarStore.AVATAR_FILE_NAME).writeBytes("not-an-image".encodeToByteArray())

        val validPng = makeTestPng(0xFF00AAFF.toInt())
        var fetchCount = 0
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrls = listOf("https://avatars.githubusercontent.com/wg2038"),
            byteFetcher = {
                fetchCount++
                validPng
            },
        )

        store.ensureLoadedOnce()

        assertEquals(1, fetchCount)
        assertNotNull(store.state.value.file)
        assertArrayEquals(validPng, store.state.value.file!!.readBytes())
    }

    @Test
    fun `AboutViewModel retries missing avatar and refreshes on avatar or update action`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = File(context.filesDir, AuthorAvatarStore.AVATAR_CACHE_DIR_NAME)
        cacheDir.deleteRecursively()

        val recoveredPng = makeTestPng(0xFF228844.toInt())
        val refreshedPng = makeTestPng(0xFF994422.toInt())
        val checkedPng = makeTestPng(0xFF551199.toInt())
        var attempt = 0
        val store = AuthorAvatarStore(
            context = context,
            dispatchers = testDispatchers(),
            avatarUrls = listOf("https://avatars.githubusercontent.com/wg2038"),
            byteFetcher = {
                attempt++
                when (attempt) {
                    1 -> null
                    2 -> recoveredPng
                    3 -> refreshedPng
                    else -> checkedPng
                }
            },
        )
        val fakeChecker = object : UpdateChecker(context, testDispatchers()) {
            override suspend fun checkLatestRelease(currentVersion: String) = UpdateCheckResult(
                release = null,
                matchingAsset = null,
                isUpdateAvailable = false,
            )
            override suspend fun fetchCommits(forceNetwork: Boolean) = CommitsFetchResult(
                commits = emptyList(),
                fromCache = false,
            )
            override suspend fun fetchReleases() = ReleasesFetchResult(
                releases = emptyList(),
                fromCache = false,
            )
        }
        val updateManager = UpdateManager(context, testDispatchers())

        val aboutVm = AboutViewModel(
            updateChecker = fakeChecker,
            updateManager = updateManager,
            authorAvatarStore = store,
        )
        runCurrent()
        assertEquals(1, attempt)
        assertEquals(null, aboutVm.uiState.value.authorAvatarFile)

        // Resuming AboutScreen sends EnsureAvatarLoaded, retrying when file is missing.
        aboutVm.onIntent(io.github.wg2038.qinggallery.ui.about.AboutIntent.EnsureAvatarLoaded)
        runCurrent()
        assertEquals(2, attempt)
        assertArrayEquals(recoveredPng, aboutVm.uiState.value.authorAvatarFile!!.readBytes())

        // Calling EnsureAvatarLoaded again with a valid cache file does not trigger extra fetches.
        aboutVm.onIntent(io.github.wg2038.qinggallery.ui.about.AboutIntent.EnsureAvatarLoaded)
        runCurrent()
        assertEquals(2, attempt)

        // Tapping avatar sends RefreshAvatarClicked and forces a fresh download.
        aboutVm.onIntent(io.github.wg2038.qinggallery.ui.about.AboutIntent.RefreshAvatarClicked)
        runCurrent()
        assertEquals(3, attempt)
        assertArrayEquals(refreshedPng, aboutVm.uiState.value.authorAvatarFile!!.readBytes())

        // Checking for updates also forces an avatar refresh.
        aboutVm.onIntent(io.github.wg2038.qinggallery.ui.about.AboutIntent.CheckUpdateClicked)
        runCurrent()
        assertEquals(4, attempt)
        assertArrayEquals(checkedPng, aboutVm.uiState.value.authorAvatarFile!!.readBytes())
    }
}
