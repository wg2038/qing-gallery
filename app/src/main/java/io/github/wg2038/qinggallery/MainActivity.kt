package io.github.wg2038.qinggallery

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.domain.model.PrivacySettings
import io.github.wg2038.qinggallery.ui.navigation.QingNavGraph
import io.github.wg2038.qinggallery.ui.security.AppLockOverlay

class MainActivity : FragmentActivity() {

    private lateinit var appContainer: QingAppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        appContainer = (application as QingGalleryApp).container

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        if (!isChangingConfigurations) {
                            appContainer.appLockManager.onAppBackgrounded()
                        }
                    }

                    Lifecycle.Event.ON_START -> {
                        appContainer.appLockManager.onAppForegrounded()
                    }

                    else -> Unit
                }
            },
        )

        setContent {
            val themeConfig by appContainer.themeConfig.collectAsStateWithLifecycle()
            val privacySettings by appContainer.securityPreferencesStore.privacySettings
                .collectAsStateWithLifecycle(initialValue = PrivacySettings())
            val isAppLocked by appContainer.appLockManager.isAppLocked.collectAsStateWithLifecycle()
            val isVaultActive by appContainer.appLockManager.isVaultScreenActive.collectAsStateWithLifecycle()

            val shouldSecureScreen = privacySettings.blockScreenshots || isAppLocked || isVaultActive
            LaunchedEffect(shouldSecureScreen) {
                if (shouldSecureScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            QingGalleryTheme(config = themeConfig) {
                Box(modifier = Modifier.fillMaxSize()) {
                    QingNavGraph(appContainer = appContainer)
                    if (isAppLocked) {
                        AppLockOverlay(
                            biometricEnabled = privacySettings.biometricEnabled,
                            onVerifyPin = { pin ->
                                appContainer.appLockManager.verifyAndUnlockApp(pin)
                            },
                            onBiometricUnlocked = {
                                appContainer.appLockManager.unlockAppViaBiometric()
                            },
                        )
                    }
                }
            }
        }
    }
}
