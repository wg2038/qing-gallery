package io.github.wg2038.qinggallery

import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.core.designsystem.theme.QingGalleryTheme
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
import io.github.wg2038.qinggallery.ui.navigation.QingNavGraph
import io.github.wg2038.qinggallery.ui.security.AppLockOverlay
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import io.github.wg2038.qinggallery.ui.security.SecureWindowFlagController
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal fun shouldAllowFirstDraw(
    isThemeLoaded: Boolean,
    isLockReady: Boolean,
    timeoutReached: Boolean,
): Boolean = (isThemeLoaded && isLockReady) || timeoutReached

/**
 * Gallery content may only be composed once both the persisted theme config and the App Lock state
 * have been read. The startup timeout may paint the plain surface mask for a responsive first
 * frame, but never mounts the media graph with default theming or an unread lock state.
 */
internal fun shouldMountGalleryContent(
    isThemeLoaded: Boolean,
    isLockReady: Boolean,
    isMomentsSnapshotReady: Boolean = true,
): Boolean = isThemeLoaded && isLockReady && isMomentsSnapshotReady

/**
 * Whether the main Activity window must carry [WindowManager.LayoutParams.FLAG_SECURE].
 * Fails closed while the persisted lock state is still loading, and remains active whenever
 * App Lock is engaged so the Activity window cannot leak before the lock Dialog attaches.
 */
internal fun shouldSecureActivityWindow(
    isLockReady: Boolean,
    isAppLocked: Boolean,
): Boolean = !isLockReady || isAppLocked

/**
 * Whether the system Recents snapshot may be enabled. Never returns true before the persisted
 * App Lock preference has finished loading.
 */
internal fun shouldEnableRecentsScreenshot(
    isLockReady: Boolean,
    appLockEnabled: Boolean,
): Boolean = isLockReady && !appLockEnabled

/**
 * Whether [QingNavGraph] may be composed into the Activity window.
 * On cold start while locked, mounting is deferred until the user unlocks at least once so
 * gallery media never composes behind the lock Dialog; once unlocked, the graph stays mounted
 * across subsequent background re-locks to preserve navigation state beneath the Activity mask.
 */
internal fun shouldMountNavGraph(
    isThemeLoaded: Boolean,
    isLockReady: Boolean,
    isAppLocked: Boolean,
    hasUnlockedSinceLaunch: Boolean,
    isMomentsSnapshotReady: Boolean = true,
): Boolean = shouldMountGalleryContent(
    isThemeLoaded = isThemeLoaded,
    isLockReady = isLockReady,
    isMomentsSnapshotReady = isMomentsSnapshotReady,
) && (!isAppLocked || hasUnlockedSinceLaunch)

class MainActivity : FragmentActivity() {

    private lateinit var appContainer: QingAppContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Fail closed on Recents snapshots and window capture before Compose mounts so no frame
        // can leak prior to DataStore confirming whether App Lock is disabled. Track this startup
        // holder through the controller so it can be released cleanly once lock state is known.
        setRecentsScreenshotEnabled(false)
        SecureWindowFlagController.acquire(window)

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
            val isMomentsSnapshotReady by appContainer.isMomentsSnapshotReady.collectAsStateWithLifecycle()
            val privacySettings by appContainer.appLockManager.privacySettings.collectAsStateWithLifecycle()
            val isAppLocked by appContainer.appLockManager.isAppLocked.collectAsStateWithLifecycle()
            val timedOut by startupTimeoutReached
            var hasUnlockedSinceLaunch by remember { mutableStateOf(false) }

            LaunchedEffect(isLockReady, isAppLocked) {
                if (isLockReady && !isAppLocked) {
                    hasUnlockedSinceLaunch = true
                }
            }

            // Protect the Activity window itself while lock state is loading or App Lock is active,
            // closing any exposure window before the lock Dialog attaches or during recreation.
            val protectActivityWindow = shouldSecureActivityWindow(
                isLockReady = isLockReady,
                isAppLocked = isAppLocked,
            )
            var startupSecureReleased by remember { mutableStateOf(false) }
            LaunchedEffect(isLockReady) {
                if (isLockReady && !startupSecureReleased) {
                    startupSecureReleased = true
                    SecureWindowFlagController.release(window)
                }
            }
            DisposableEffect(protectActivityWindow, window) {
                if (!protectActivityWindow) return@DisposableEffect onDispose {}
                SecureWindowFlagController.acquire(window)
                onDispose {
                    SecureWindowFlagController.release(window)
                }
            }

            // With App Lock active (or before lock state is loaded) the Recents snapshot must not
            // expose gallery content. Only relax once persisted lock state has been read.
            LaunchedEffect(isLockReady, privacySettings.appLockEnabled) {
                if (isLockReady) {
                    setRecentsScreenshotEnabled(
                        shouldEnableRecentsScreenshot(
                            isLockReady = isLockReady,
                            appLockEnabled = privacySettings.appLockEnabled,
                        ),
                    )
                }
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
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface),
                ) {
                    // While the lock store is still being read the box above stays a pure surface
                    // mask; the navigation graph is only mounted after readiness is confirmed and
                    // after the first unlock when starting locked.
                    if (
                        shouldMountGalleryContent(
                            isThemeLoaded = isThemeLoaded,
                            isLockReady = isLockReady,
                            isMomentsSnapshotReady = isMomentsSnapshotReady,
                        )
                    ) {
                        if (
                            shouldMountNavGraph(
                                isThemeLoaded = isThemeLoaded,
                                isLockReady = isLockReady,
                                isAppLocked = isAppLocked,
                                hasUnlockedSinceLaunch = hasUnlockedSinceLaunch,
                                isMomentsSnapshotReady = isMomentsSnapshotReady,
                            )
                        ) {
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
                                )
                            }
                        }
                        if (isAppLocked) {
                            // Opaque Activity-window mask painted directly in the main window so
                            // locked gallery content can never flash before the Dialog attaches.
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = MaterialTheme.colorScheme.background,
                            ) {}
                            AppLockOverlay(
                                biometricEnabled = privacySettings.biometricEnabled,
                                pinAttemptState = appContainer.securityPreferencesStore.pinAttemptState,
                                onVerifyPin = { pin ->
                                    val result = appContainer.appLockManager.verifyAndUnlockApp(pin)
                                    if (result is PinVerificationResult.Success &&
                                        appContainer.appLockManager.privacySettings.value.biometricEnabled
                                    ) {
                                        withContext(NonCancellable + appContainer.dispatchers.io) {
                                            BiometricAuthHelper.ensureBiometricKeyAfterPinVerified(applicationContext)
                                        }
                                    }
                                    result
                                },
                                onBiometricUnlocked = {
                                    appContainer.appLockManager.unlockAppViaBiometric()
                                },
                                onReanchorLockout = {
                                    appContainer.securityPreferencesStore.reanchorLockoutIfFromPreviousBoot()
                                },
                                useDialogWindow = hasUnlockedSinceLaunch,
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
