package io.github.wg2038.qinggallery.ui.onboarding

import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionSnapshot

/**
 * MVI ViewModel coordinating Android 13+/14+ local photo permission onboarding.
 */
class PermissionOnboardingViewModel(
    initialSnapshot: MediaPermissionSnapshot,
) : MviViewModel<PermissionOnboardingUiState, PermissionOnboardingIntent, PermissionOnboardingEffect>(
    initialState = PermissionOnboardingUiState(
        accessLevel = initialSnapshot.accessLevel,
    ),
) {
    private var navigationEmitted = false

    override fun onIntent(intent: PermissionOnboardingIntent) {
        when (intent) {
            PermissionOnboardingIntent.GrantAccessClicked -> {
                if (currentState.showSettingsFallback) {
                    sendEffect(PermissionOnboardingEffect.OpenAppSettings)
                } else {
                    sendEffect(PermissionOnboardingEffect.LaunchSystemPermissionPrompt)
                }
            }

            PermissionOnboardingIntent.OpenSettingsClicked -> {
                sendEffect(PermissionOnboardingEffect.OpenAppSettings)
            }

            is PermissionOnboardingIntent.PermissionResultReceived -> {
                handlePermissionSnapshot(
                    snapshot = intent.snapshot,
                    canRequestAgain = intent.canRequestAgain,
                    isUserAttempt = true,
                )
            }

            is PermissionOnboardingIntent.LifecyclePermissionRefreshed -> {
                handlePermissionSnapshot(
                    snapshot = intent.snapshot,
                    canRequestAgain = true,
                    isUserAttempt = false,
                )
            }
        }
    }

    private fun handlePermissionSnapshot(
        snapshot: MediaPermissionSnapshot,
        canRequestAgain: Boolean,
        isUserAttempt: Boolean,
    ) {
        val level = snapshot.accessLevel
        if (level != MediaAccessLevel.DENIED) {
            setState {
                copy(
                    accessLevel = level,
                    showSettingsFallback = false,
                )
            }
            if (!navigationEmitted) {
                navigationEmitted = true
                sendEffect(PermissionOnboardingEffect.NavigateToMainGallery)
            }
        } else {
            setState {
                val nextAttempts = if (isUserAttempt) requestAttemptCount + 1 else requestAttemptCount
                copy(
                    accessLevel = MediaAccessLevel.DENIED,
                    requestAttemptCount = nextAttempts,
                    showSettingsFallback = isUserAttempt && !canRequestAgain,
                )
            }
        }
    }
}
