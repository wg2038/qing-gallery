package io.github.wg2038.qinggallery

import android.app.Application
import android.content.Context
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
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.mediastore.MediaContentObserver
import io.github.wg2038.qinggallery.data.mediastore.MediaStoreScanner
import io.github.wg2038.qinggallery.data.repository.MediaRepositoryImpl
import io.github.wg2038.qinggallery.data.repository.PreferencesRepositoryImpl
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    val themeConfig: StateFlow<QingThemeConfig> = preferencesRepository.themeConfig.stateIn(
        scope = appScope,
        started = SharingStarted.Eagerly,
        initialValue = QingThemeConfig(),
    )

    fun updateThemeConfig(config: QingThemeConfig) {
        appScope.launch {
            preferencesRepository.setThemeConfig(config)
        }
    }
}

class QingGalleryApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: QingAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        container = QingAppContainer(this)
    }

    private fun installCrashLogger() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val baseDir = getExternalFilesDir(null) ?: filesDir
                val crashFile = java.io.File(baseDir, "last_crash.txt")
                val trace = java.io.StringWriter().also { writer ->
                    throwable.printStackTrace(java.io.PrintWriter(writer))
                }.toString()
                crashFile.writeText(
                    "Thread: ${thread.name}\n$trace",
                    Charsets.UTF_8,
                )
            }
            previousHandler?.uncaughtException(thread, throwable)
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
                add(VideoFrameDecoder.Factory())
                add(AnimatedImageDecoder.Factory())
                add(SvgDecoder.Factory())
            }
            .crossfade(180)
            .build()
}
