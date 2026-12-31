package io.github.wg2038.qinggallery

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.work.WorkManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.prewarmPrimaryFonts
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.media.CANONICAL_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.MediaStoreThumbnailFetcher
import io.github.wg2038.qinggallery.data.media.ThumbnailDiskStore
import io.github.wg2038.qinggallery.data.media.ThumbnailRequestPriority
import io.github.wg2038.qinggallery.data.media.buildMediaGridThumbnailRequest
import io.github.wg2038.qinggallery.data.media.mediaThumbnailDiskCacheKey
import io.github.wg2038.qinggallery.data.media.MediaThumbnailKeyer
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.data.media.RawImageDecoder
import io.github.wg2038.qinggallery.data.media.ScrollThrottleController
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.data.repository.MediaRepositoryImpl
import io.github.wg2038.qinggallery.data.repository.PreferencesRepositoryImpl
import io.github.wg2038.qinggallery.data.security.AppLockManager
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.data.update.AuthorAvatarStore
import io.github.wg2038.qinggallery.data.update.UpdateCheckOutcome
import io.github.wg2038.qinggallery.data.update.UpdateCheckResult
import io.github.wg2038.qinggallery.data.update.UpdateChecker
import io.github.wg2038.qinggallery.data.update.UpdateManager
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.usecase.MemoryScopeRegistry
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.crash.CrashRecoveryActivity
import io.github.wg2038.qinggallery.ui.moments.MomentsRediscoverSession
import io.github.wg2038.qinggallery.ui.moments.MomentsSnapshotStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/**
 * Lightweight dependency container initialized at app startup.
 */
class QingAppContainer internal constructor(
    context: Context,
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    private val preferencesRepositoryFactory: ((Context) -> PreferencesRepository)? = null,
    private val securityStoreFactory: ((Context) -> SecurityPreferencesStore)? = null,
) {
    constructor(
        context: Context,
        dispatchers: DispatcherProvider = DefaultDispatcherProvider,
    ) : this(
        context = context,
        dispatchers = dispatchers,
        preferencesRepositoryFactory = null,
        securityStoreFactory = null,
    )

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
    val memoryScopeRegistry: MemoryScopeRegistry by lazy {
        MemoryScopeRegistry()
    }
    val momentsRediscoverSession: MomentsRediscoverSession by lazy {
        MomentsRediscoverSession(
            snapshotStore = MomentsSnapshotStore(appContext.filesDir.resolve(MOMENTS_SNAPSHOT_FILE)),
        )
    }
    val thumbnailDiskStore: ThumbnailDiskStore by lazy {
        ThumbnailDiskStore(appContext.filesDir.resolve("qing_thumbnails"))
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
        preferencesRepositoryFactory?.invoke(appContext) ?: PreferencesRepositoryImpl(
            context = appContext,
            onHiddenBucketsChanged = momentsRediscoverSession::syncHiddenBucketIds,
        )
    }
    val mediaRepository: MediaRepository by lazy {
        MediaRepositoryImpl(
            mediaDao = database.mediaDao(),
            scanner = MediaStoreScanner(appContext.contentResolver),
            contentObserver = MediaContentObserver(appContext.contentResolver),
            preferencesRepository = preferencesRepository,
            dispatchers = dispatchers,
            canBrowseLibrary = { MediaPermissionChecker.readSnapshot(appContext).canBrowseLibrary },
            appLocaleProvider = {
                appContext.resources.configuration.locales.let { locales ->
                    if (locales.isEmpty) java.util.Locale.getDefault() else locales[0]
                }
            },
            mediaStoreGenerationProvider = {
                // Partial photo grants can be edited in system Settings without advancing the
                // volume-wide MediaStore generation, so always run an incremental stamp diff.
                if (MediaPermissionChecker.readSnapshot(appContext).accessLevel == MediaAccessLevel.PARTIAL) {
                    null
                } else {
                    runCatching { MediaStore.getGeneration(appContext, MediaStore.VOLUME_EXTERNAL) }.getOrNull()
                }
            },
            isPartialAccessProvider = {
                MediaPermissionChecker.readSnapshot(appContext).accessLevel == MediaAccessLevel.PARTIAL
            },
            onMediaVisibilityChanged = momentsRediscoverSession::invalidate,
        )
    }
    val securityPreferencesStore: SecurityPreferencesStore by lazy {
        securityStoreFactory?.invoke(appContext) ?: SecurityPreferencesStore(appContext)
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

    private val _isMomentsSnapshotReady = MutableStateFlow(false)
    val isMomentsSnapshotReady: StateFlow<Boolean> = _isMomentsSnapshotReady.asStateFlow()

    private val _availableUpdate = MutableStateFlow<UpdateCheckResult?>(null)
    val availableUpdate: StateFlow<UpdateCheckResult?> = _availableUpdate.asStateFlow()

    private val _hasUpdateBadge = MutableStateFlow(false)
    val hasUpdateBadge: StateFlow<Boolean> = _hasUpdateBadge.asStateFlow()

    fun publishUpdateCheckResult(result: UpdateCheckResult) {
        val available = result.takeIf {
            it.outcome == UpdateCheckOutcome.UPDATE_AVAILABLE && it.release != null
        }
        _availableUpdate.value = available
        _hasUpdateBadge.value = available != null
    }

    init {
        appScope.launch {
            preferencesRepository.settings
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    Log.e(TAG, "Failed to load user preferences; falling back to defaults", throwable)
                    _isThemeConfigLoaded.value = true
                    momentsRediscoverSession.clearKnownHiddenBucketIds()
                }
                .collect { settings ->
                    _settingsSnapshot.value = settings
                    _themeConfig.value = settings.themeConfig
                    _isThemeConfigLoaded.value = true
                    momentsRediscoverSession.syncHiddenBucketIds(settings.hiddenBucketIds)
                }
        }
        // Restore the last rendered Moments projection off the main thread so a quick cold-start
        // entry can paint content on its first frame instead of flashing a loading placeholder.
        appScope.launch(dispatchers.io) {
            try {
                momentsRediscoverSession.restoreFromDisk()
            } finally {
                _isMomentsSnapshotReady.value = true
            }
        }
        // Start initial AppLock DataStore collection immediately alongside theme config.
        appLockManager
    }

    fun prewarmFontsAsync() {
        appScope.launch(dispatchers.io) {
            prewarmPrimaryFonts(appContext)
        }
    }

    /**
     * Builds the Coil singleton off the main thread. The first grid composition would otherwise
     * open the disk-cache journal and register every decoder inside the first frame.
     */
    fun prewarmImageLoaderAsync() {
        appScope.launch(dispatchers.io) {
            try {
                SingletonImageLoader.get(appContext)
            } catch (_: RuntimeException) {
                // Coil will retry lazily on the first grid bind.
            }
        }
    }

    fun scheduleDeferredStartupWork() {
        appScope.launch(dispatchers.io) {
            delay(DEFERRED_STARTUP_WORK_DELAY_MS)
            runStartupWorkSafely { cancelLegacyTrashCleanupWork(appContext) }
            runStartupWorkSafely { ReverseGeocodeWorker.enqueueIncremental(appContext) }
            try {
                val dailyResult = updateChecker.checkLatestReleaseIfDailyDue(BuildConfig.VERSION_NAME)
                publishUpdateCheckResult(dailyResult)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Silent daily update probe must never disrupt app startup.
            }
        }
        appScope.launch(dispatchers.io) {
            delay(THUMBNAIL_WARM_START_DELAY_MS)
            warmRecentThumbnails()
        }
    }

    private suspend fun warmRecentThumbnails() {
        // Respect App Lock and media-permission boundaries before querying or decoding any
        // thumbnails so locked cold starts never decode private media and ungranted launches
        // never suspend indefinitely waiting for non-empty timeline rows.
        appLockManager.isLockStateReady.first { it }
        appLockManager.isAppLocked.first { !it }
        if (!MediaPermissionChecker.readSnapshot(appContext).canBrowseLibrary) return

        val recentItems = try {
            mediaRepository.observeTimelineMedia()
                .filter { it.isNotEmpty() }
                .first()
                .take(THUMBNAIL_WARM_RECENT_LIMIT)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }
        if (recentItems.isEmpty()) return
        val store = thumbnailDiskStore
        val loader = try {
            SingletonImageLoader.get(appContext)
        } catch (_: RuntimeException) {
            return
        }
        for (media in recentItems) {
            if (appLockManager.isAppLocked.value) return
            val diskKey = mediaThumbnailDiskCacheKey(
                mediaId = media.id,
                dateModifiedSeconds = media.dateModifiedSeconds,
                mediaType = media.mediaType,
            )
            if (store.contains(diskKey)) continue
            while (scrollThrottleController.isScrolling() || MediaStoreThumbnailFetcher.hasVisibleRequests()) {
                delay(THUMBNAIL_WARM_RETRY_DELAY_MS)
            }
            if (store.contains(diskKey)) continue
            val request = buildMediaGridThumbnailRequest(
                context = appContext,
                media = media,
                targetPx = CANONICAL_THUMBNAIL_TARGET_PX,
                priority = ThumbnailRequestPriority.BACKGROUND,
            )
            try {
                loader.execute(request)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Warm-up is best effort; visible requests will retry on demand.
            }
            delay(THUMBNAIL_WARM_GAP_MS)
        }
    }

    private inline fun runStartupWorkSafely(block: () -> Unit) {
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: RuntimeException) {
            // Best-effort deferred maintenance should never terminate process startup.
        }
    }

    private companion object {
        const val TAG = "QingAppContainer"
        const val MOMENTS_SNAPSHOT_FILE = "moments_snapshot.json"
        const val DEFERRED_STARTUP_WORK_DELAY_MS = 2_500L
        const val THUMBNAIL_WARM_START_DELAY_MS = 400L
        const val THUMBNAIL_WARM_RECENT_LIMIT = 180
        const val THUMBNAIL_WARM_GAP_MS = 24L
        const val THUMBNAIL_WARM_RETRY_DELAY_MS = 120L
    }
}

/** Cap for the stack trace carried in the crash-recovery Intent extra. */
private const val MAX_CRASH_TRACE_EXTRA_CHARS = 64 * 1024

class QingGalleryApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: QingAppContainer
        private set

    private val crashHandled = AtomicBoolean(false)

    // Tracks whether any activity is started, mirroring the process-level
    // STARTED state: the crash handler uses it to only launch the recovery
    // screen from the foreground.
    private val startedActivityCount = AtomicInteger(0)

    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        registerForegroundTracking()
        installCrashRecoveryHandler()
        container = QingAppContainer(this)
        container.prewarmImageLoaderAsync()
        container.prewarmFontsAsync()
        container.scheduleDeferredStartupWork()
    }

    private fun isCrashProcess(): Boolean = getProcessName().endsWith(":crash")

    private fun registerForegroundTracking() {
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) {
                    startedActivityCount.incrementAndGet()
                }

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) {
                    startedActivityCount.updateAndGet { value -> (value - 1).coerceAtLeast(0) }
                }

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    private fun isAppInForeground(): Boolean = startedActivityCount.get() > 0

    private fun installCrashRecoveryHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            // Only the first crash wins: concurrent faults on several threads
            // must not race into recovery launches and process exits together.
            if (crashHandled.compareAndSet(false, true)) {
                var launchedRecovery = false
                try {
                    val summary = safeCrashSummary(throwable)
                    try {
                        Log.e("QingGalleryApp", summary, throwable)
                    } catch (_: Throwable) {
                        // Best-effort logging; never let OOM during log formatting abort recovery.
                    }
                    val fullTrace = buildCrashReportText(thread.name, throwable)
                    try {
                        File(filesDir, "last_crash.txt").writeText(fullTrace, Charsets.UTF_8)
                    } catch (_: Throwable) {
                        // Crash reporting is best effort; the recovery screen still receives the trace.
                    }
                    // Background crashes must not yank the user into a recovery
                    // screen: hand those straight to the previous handler.
                    val isForeground = isAppInForeground()
                    launchedRecovery = if (isForeground) {
                        try {
                            startActivity(
                                CrashRecoveryActivity.createLaunchIntent(
                                    context = this,
                                    summary = summary.take(512),
                                    // A deep recursive crash can produce a trace far beyond
                                    // the Binder transaction limit; the full text is already
                                    // in last_crash.txt, so only a bounded prefix goes in
                                    // the Intent extra.
                                    stackTrace = fullTrace.take(MAX_CRASH_TRACE_EXTRA_CHARS),
                                ),
                            )
                            true
                        } catch (_: Throwable) {
                            false
                        }
                    } else {
                        false
                    }
                } catch (_: Throwable) {
                    launchedRecovery = false
                } finally {
                    if (!launchedRecovery && previousHandler != null) {
                        try {
                            previousHandler.uncaughtException(thread, throwable)
                        } catch (_: Throwable) {
                            Process.killProcess(Process.myPid())
                            exitProcess(10)
                        }
                    } else {
                        Process.killProcess(Process.myPid())
                        exitProcess(10)
                    }
                }
            }
        }
    }

    private fun buildCrashReportText(threadName: String, throwable: Throwable): String =
        formatCrashReportSafe(threadName, throwable)

    override fun newImageLoader(context: Context): ImageLoader {
        // The :crash process returns from onCreate before the container exists;
        // never touch its lateinit members there.
        if (isCrashProcess()) return ImageLoader.Builder(context).build()
        return ImageLoader.Builder(context)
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
                add(MediaThumbnailKeyer())
                if (::container.isInitialized) {
                    add(
                        MediaStoreThumbnailFetcher.Factory(
                            context = context.applicationContext,
                            throttleController = container.scrollThrottleController,
                            diskStore = container.thumbnailDiskStore,
                        ),
                    )
                }
                add(VideoFrameDecoder.Factory())
                add(AnimatedImageDecoder.Factory())
                add(RawImageDecoder.Factory())
            }
            .crossfade(false)
            .build()
    }
}

internal fun safeCrashSummary(throwable: Throwable): String = try {
    val name = throwable::class.java.simpleName.ifEmpty { "Throwable" }
    val msg = throwable.message ?: "Unexpected error"
    "$name: $msg"
} catch (_: Throwable) {
    "Fatal error"
}

internal fun formatCrashReportSafe(
    threadName: String,
    throwable: Throwable,
    traceFormatter: (Throwable) -> String = { t ->
        StringWriter().also { writer ->
            t.printStackTrace(PrintWriter(writer))
        }.toString()
    },
): String = try {
    val trace = traceFormatter(throwable)
    buildString {
        appendLine("Qing Gallery Crash Report")
        appendLine("Time: ${Instant.now()}")
        appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Thread: $threadName")
        appendLine()
        append(trace)
    }
} catch (_: Throwable) {
    safeCrashSummary(throwable)
}

/**
 * Cancels WorkManager jobs scheduled by older builds that enforced in-app trash retention.
 * MediaStore's system trash lifecycle now owns automatic expiry.
 */
private fun cancelLegacyTrashCleanupWork(context: Context) {
    if (!WorkManager.isInitialized()) return
    val workManager = WorkManager.getInstance(context)
    workManager.cancelUniqueWork("qing_trash_retention_cleanup")
    workManager.cancelUniqueWork("qing_trash_retention_check_once")
}
