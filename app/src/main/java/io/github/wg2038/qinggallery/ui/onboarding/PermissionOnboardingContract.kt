package io.github.wg2038.qinggallery.ui.onboarding

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionSnapshot

/**
 * Immutable UI state for the Android 13+/14+ permission onboarding experience.
 */
data class PermissionOnboardingUiState(
    val accessLevel: MediaAccessLevel = MediaAccessLevel.DENIED,
    val showSettingsFallback: Boolean = false,
    val requestAttemptCount: Int = 0,
) : UiState

/**
 * User and system intents handled by [PermissionOnboardingViewModel].
 */
sealed interface PermissionOnboardingIntent : UiIntent {
    data object GrantAccessClicked : PermissionOnboardingIntent
    data object OpenSettingsClicked : PermissionOnboardingIntent
    data class PermissionResultReceived(
        val snapshot: MediaPermissionSnapshot,
        val canRequestAgain: Boolean,
    ) : PermissionOnboardingIntent

    data class LifecyclePermissionRefreshed(
        val snapshot: MediaPermissionSnapshot,
    ) : PermissionOnboardingIntent
}

/**
 * One-shot side effects emitted by [PermissionOnboardingViewModel].
 */
sealed interface PermissionOnboardingEffect : UiEffect {
    data object LaunchSystemPermissionPrompt : PermissionOnboardingEffect
    data object OpenAppSettings : PermissionOnboardingEffect
    data object NavigateToMainGallery : PermissionOnboardingEffect
}
