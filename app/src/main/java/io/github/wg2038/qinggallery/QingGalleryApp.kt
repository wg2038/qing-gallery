package io.github.wg2038.qinggallery

import android.app.Application
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight dependency container initialized at app startup.
 * Extended cleanly across Phase 2-4 with MediaRepository, Room database, and DataStore preferences.
 */
class QingAppContainer(
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider,
) {
    private val _themeConfig = MutableStateFlow(QingThemeConfig())
    val themeConfig: StateFlow<QingThemeConfig> = _themeConfig.asStateFlow()

    fun updateThemeConfig(config: QingThemeConfig) {
        _themeConfig.value = config
    }
}

class QingGalleryApp : Application() {
    lateinit var container: QingAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = QingAppContainer()
    }
}
