package io.github.wg2038.qinggallery

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import coil3.video.VideoFrameDecoder
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.prewarmPrimaryFonts
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.media.HttpUrlCoilFetcher
import io.github.wg2038.qinggallery.data.media.MediaStoreThumbnailFetcher
import io.github.wg2038.qinggallery.data.media.MediaThumbnailKeyer
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.data.media.RawImageDecoder
import io.github.wg2038.qinggallery.data.media.ScrollThrottleController
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.data.repository.MediaRepositoryImpl
import io.github.wg2038.qinggallery.data.repository.PreferencesRepositoryImpl
import io.github.wg2038.qinggallery.data.security.AppLockManager
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import io.github.wg2038.qinggallery.data.update.UpdateManager
import io.github.wg2038.qinggallery.data.vault.LockedVaultRepositoryImpl
import io.github.wg2038.qinggallery.data.vault.VaultThumbnailFetcher
import io.github.wg2038.qinggallery.data.vault.VaultThumbnailKeyer
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.data.worker.TrashCleanupWorker
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.crash.CrashRecoveryActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import kotlin.system.exitProcess

/**
 * Lightweight dependency container initialized at app startup.
 */
class QingAppContainer(
    context: Context,
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + dispatchers.main)

    val database: QingDatabase by lazy { QingDatabase.create(appContext) }
    val exifResolver: LocalExifResolver by lazy { LocalExifResolver(appContext, dispatchers) }
    val motionPhotoExtractor: MotionPhotoExtractor by lazy {
        MotionPhotoExtractor(appContext, dispatchers)
    }
    val scrollThrottleController: ScrollThrottleController by lazy {
        ScrollThrottleController()
    }
    val updateChecker: UpdateChecker by lazy {
        UpdateChecker(appContext, dispatchers)
    }
    val authorAvatarStore: AuthorAvatarStore by lazy {
        AuthorAvatarStore(appContext, dispatchers)
    }
    val updateManager: UpdateManager by lazy {
        UpdateManager(appContext, dispatchers)
    }
    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepositoryImpl(appContext)
    }
    val mediaRepository: MediaRepository by lazy {
        MediaRepositoryImpl(
            mediaDao = database.mediaDao(),
            scanner = MediaStoreScanner(appContext.contentResolver),
            contentObserver = MediaContentObserver(appContext.contentResolver),
            preferencesRepository = preferencesRepository,
            dispatchers = dispatchers,
        )
    }
    val securityPreferencesStore: SecurityPreferencesStore by lazy {
        SecurityPreferencesStore(appContext)
    }
    val keystoreVaultKeyProvider: KeystoreVaultKeyProvider by lazy {
        KeystoreVaultKeyProvider(appContext)
    }
    val lockedVaultRepository: LockedVaultRepository by lazy {
        LockedVaultRepositoryImpl(
            context = appContext,
            keyProvider = keystoreVaultKeyProvider,
            dispatchers = dispatchers,
        )
    }
    val appLockManager: AppLockManager by lazy {
        AppLockManager(
            securityStore = securityPreferencesStore,
            scope = appScope,
        )
    }

    private val _settingsSnapshot = MutableStateFlow(UserGallerySettings())
    val settingsSnapshot: StateFlow<UserGallerySettings> = _settingsSnapshot.asStateFlow()

    private val _themeConfig = MutableStateFlow(QingThemeConfig())
    val themeConfig: StateFlow<QingThemeConfig> = _themeConfig.asStateFlow()

    private val _isThemeConfigLoaded = MutableStateFlow(false)
    val isThemeConfigLoaded: StateFlow<Boolean> = _isThemeConfigLoaded.asStateFlow()

    init {
        appScope.launch {
            preferencesRepository.settings.collect { settings ->
                _settingsSnapshot.value = settings
                _themeConfig.value = settings.themeConfig
                _isThemeConfigLoaded.value = true
            }
        }
        // Start initial AppLock DataStore collection immediately alongside theme config.
        appLockManager
    }

    fun updateThemeConfig(config: QingThemeConfig) {
        appScope.launch {
            preferencesRepository.setThemeConfig(config)
        }
    }

    fun prewarmFontsAsync() {
        appScope.launch(dispatchers.io) {
            prewarmPrimaryFonts(appContext)
        }
    }

    fun scheduleDeferredStartupWork() {
        appScope.launch(dispatchers.io) {
            delay(DEFERRED_STARTUP_WORK_DELAY_MS)
            runStartupWorkSafely { TrashCleanupWorker.schedulePeriodic(appContext) }
            runStartupWorkSafely { ReverseGeocodeWorker.enqueueIncremental(appContext) }
            runStartupWorkSafely {
                val workManager = WorkManager.getInstance(appContext)
                workManager.cancelUniqueWork(LEGACY_UPDATE_CHECK_WORK_NAME)
                workManager.cancelUniqueWork(LEGACY_AI_INDEXER_WORK_NAME)
            }
            cleanupLegacyAiArtifacts()
        }
    }

    fun cleanupLegacyAiArtifactsAsync() {
        appScope.launch(dispatchers.io) {
            cleanupLegacyAiArtifacts()
        }
    }

    private fun cleanupLegacyAiArtifacts() {
        runCatching { File(appContext.filesDir, "ai_models").deleteRecursively() }
        runCatching { File(appContext.filesDir, "face_thumbs").deleteRecursively() }
    }

    private inline fun runStartupWorkSafely(block: () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Best-effort deferred maintenance should never terminate process startup.
        }
    }

    private companion object {
        const val DEFERRED_STARTUP_WORK_DELAY_MS = 2_500L
        const val LEGACY_UPDATE_CHECK_WORK_NAME = "qing_periodic_update_check"
        const val LEGACY_AI_INDEXER_WORK_NAME = "qing_local_ai_indexer"
    }
}

class QingGalleryApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: QingAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        installCrashRecoveryHandler()
        container = QingAppContainer(this)
        container.prewarmFontsAsync()
        container.scheduleDeferredStartupWork()
    }

    private fun isCrashProcess(): Boolean {
        val processName = getProcessNameCompat()
        return processName.endsWith(":crash")
    }

    private fun getProcessNameCompat(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return getProcessName()
        }
        val pid = Process.myPid()
        val am = getSystemService(ACTIVITY_SERVICE) as? ActivityManager
        return am?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName.orEmpty()
    }

    private fun installCrashRecoveryHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val summary = "${throwable::class.java.simpleName}: ${throwable.message ?: "Unexpected error"}"
            val fullTrace = buildCrashReportText(thread.name, throwable)
            runCatching {
                val baseDir = getExternalFilesDir(null) ?: filesDir
                File(baseDir, "last_crash.txt").writeText(fullTrace, Charsets.UTF_8)
            }
            val launchedRecovery = runCatching {
                startActivity(
                    CrashRecoveryActivity.createLaunchIntent(
                        context = this,
                        summary = summary,
                        stackTrace = fullTrace,
                    ),
                )
            }.isSuccess
            if (!launchedRecovery && previousHandler != null) {
                previousHandler.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    private fun buildCrashReportText(threadName: String, throwable: Throwable): String {
        val trace = StringWriter().also { writer ->
            throwable.printStackTrace(PrintWriter(writer))
        }.toString()
        return buildString {
            appendLine("Qing Gallery Crash Report")
            appendLine("Time: ${Instant.now()}")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Thread: $threadName")
            appendLine()
            append(trace)
        }
    }

    override fun newImageLoader(context: Context): ImageLoader =
        ImageLoader.Builder(context)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("qing_image_cache"))
                    .maxSizeBytes(128L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(HttpUrlCoilFetcher.Factory())
                add(MediaThumbnailKeyer())
                add(MediaStoreThumbnailFetcher.Factory(context.applicationContext, container.scrollThrottleController))
                add(VideoFrameDecoder.Factory())
                add(AnimatedImageDecoder.Factory())
                add(SvgDecoder.Factory())
                add(RawImageDecoder.Factory())
                add(VaultThumbnailKeyer())
                add(VaultThumbnailFetcher.Factory(container.lockedVaultRepository))
            }
            .crossfade(false)
            .build()
}
