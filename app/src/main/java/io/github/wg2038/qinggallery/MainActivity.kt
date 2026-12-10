package io.github.wg2038.qinggallery

import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.ui.navigation.QingNavGraph
import io.github.wg2038.qinggallery.ui.security.AppLockOverlay

internal fun shouldAllowFirstDraw(
    isThemeLoaded: Boolean,
    isLockReady: Boolean,
    timeoutReached: Boolean,
): Boolean = (isThemeLoaded && isLockReady) || timeoutReached

/**
 * Gallery content may only be composed once the persisted App Lock state has been read.
 * A timed-out first frame may paint the plain surface mask, but never the media graph: while
 * [isLockReady] is false the locked flag still defaults to false and would expose the library.
 */
internal fun shouldMountGalleryContent(
    isThemeLoaded: Boolean,
    isLockReady: Boolean,
    timeoutReached: Boolean,
): Boolean = shouldAllowFirstDraw(isThemeLoaded, isLockReady, timeoutReached) && isLockReady

class MainActivity : FragmentActivity() {

    private lateinit var appContainer: QingAppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        appContainer = (application as QingGalleryApp).container

        val startupTimeoutReached = mutableStateOf(false)
        val contentView: View = findViewById(android.R.id.content)
        val timeoutRunnable = Runnable {
            startupTimeoutReached.value = true
            contentView.invalidate()
        }
        val preDrawListener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val allowDraw = shouldAllowFirstDraw(
                    isThemeLoaded = appContainer.isThemeConfigLoaded.value,
                    isLockReady = appContainer.appLockManager.isLockStateReady.value,
                    timeoutReached = startupTimeoutReached.value,
                )
                if (allowDraw) {
                    contentView.removeCallbacks(timeoutRunnable)
                    if (contentView.viewTreeObserver.isAlive) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                    }
                    return true
                }
                return false
            }
        }
        val initiallyReady = shouldAllowFirstDraw(
            isThemeLoaded = appContainer.isThemeConfigLoaded.value,
            isLockReady = appContainer.appLockManager.isLockStateReady.value,
            timeoutReached = false,
        )
        if (!initiallyReady) {
            contentView.postDelayed(timeoutRunnable, STARTUP_GATE_TIMEOUT_MS)
            contentView.viewTreeObserver.addOnPreDrawListener(preDrawListener)
        }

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

                    Lifecycle.Event.ON_DESTROY -> {
                        contentView.removeCallbacks(timeoutRunnable)
                        if (contentView.viewTreeObserver.isAlive) {
                            contentView.viewTreeObserver.removeOnPreDrawListener(preDrawListener)
                        }
                    }

                    else -> Unit
                }
            },
        )

        setContent {
            val themeConfig by appContainer.themeConfig.collectAsStateWithLifecycle()
            val isThemeLoaded by appContainer.isThemeConfigLoaded.collectAsStateWithLifecycle()
            val isLockReady by appContainer.appLockManager.isLockStateReady.collectAsStateWithLifecycle()
            val privacySettings by appContainer.appLockManager.privacySettings.collectAsStateWithLifecycle()
            val isAppLocked by appContainer.appLockManager.isAppLocked.collectAsStateWithLifecycle()
            val timedOut by startupTimeoutReached

            // With App Lock active the Recents snapshot must not expose gallery content.
            LaunchedEffect(privacySettings.appLockEnabled) {
                setRecentsScreenshotEnabled(!privacySettings.appLockEnabled)
            }

            val focusManager = LocalFocusManager.current
            LaunchedEffect(isAppLocked) {
                if (isAppLocked) {
                    focusManager.clearFocus(force = true)
                }
            }

            if (!shouldAllowFirstDraw(isThemeLoaded, isLockReady, timedOut)) {
                return@setContent
            }

            QingGalleryTheme(config = themeConfig) {
                // Held as state and only read by the lock overlay's back handler: navigation inside
                // the graph must not recompose the activity content (and the whole gallery with it).
                val isAtRootDestination = remember { mutableStateOf(true) }
                val onAtRootDestinationChanged = remember {
                    { atRoot: Boolean -> isAtRootDestination.value = atRoot }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    // While the lock store is still being read the box above stays a pure surface
                    // mask; the navigation graph is only mounted after readiness is confirmed.
                    if (shouldMountGalleryContent(isThemeLoaded, isLockReady, timedOut)) {
                        // While locked, hide the underlying graph from TalkBack and
                        // keyboard/hardware focus traversal; the lock Dialog owns
                        // interaction in its own window.
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (isAppLocked) Modifier.clearAndSetSemantics {} else Modifier)
                                .then(if (isAppLocked) Modifier.focusProperties { canFocus = false } else Modifier),
                        ) {
                            QingNavGraph(
                                appContainer = appContainer,
                                onAtRootDestinationChanged = onAtRootDestinationChanged,
                            )
                        }
                        if (isAppLocked) {
                            AppLockOverlay(
                                biometricEnabled = privacySettings.biometricEnabled,
                                pinAttemptState = appContainer.securityPreferencesStore.pinAttemptState,
                                isAtRootDestination = isAtRootDestination,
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

    internal companion object {
        internal const val STARTUP_GATE_TIMEOUT_MS = 150L
    }
}
