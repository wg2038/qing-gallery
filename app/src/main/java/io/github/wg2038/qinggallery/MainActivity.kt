package io.github.wg2038.qinggallery

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.ui.navigation.QingNavGraph

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val appContainer = (application as QingGalleryApp).container

        setContent {
            val themeConfig by appContainer.themeConfig.collectAsStateWithLifecycle()

            QingGalleryTheme(config = themeConfig) {
                QingNavGraph(
                    appContainer = appContainer,
                    themeConfig = themeConfig,
                    onThemeConfigChange = appContainer::updateThemeConfig,
                )
            }
        }
    }
}
