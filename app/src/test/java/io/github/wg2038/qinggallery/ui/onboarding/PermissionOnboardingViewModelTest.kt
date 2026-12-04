package io.github.wg2038.qinggallery.ui.onboarding

import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PermissionOnboardingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `grant click emits system permission prompt when not blocked`() = runTest {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )

        vm.onIntent(PermissionOnboardingIntent.GrantAccessClicked)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            PermissionOnboardingEffect.LaunchSystemPermissionPrompt,
            vm.effects.first(),
        )
    }

    @Test
    fun `denied without rationale switches CTA to system settings fallback`() = runTest {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )

        vm.onIntent(
            PermissionOnboardingIntent.PermissionResultReceived(
                snapshot = MediaPermissionSnapshot(
                    hasImages = false,
                    hasVideo = false,
                    hasPartialSelected = false,
                ),
                canRequestAgain = false,
            ),
        )

        assertTrue(vm.uiState.value.showSettingsFallback)
        assertEquals(1, vm.uiState.value.requestAttemptCount)

        vm.onIntent(PermissionOnboardingIntent.GrantAccessClicked)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(PermissionOnboardingEffect.OpenAppSettings, vm.effects.first())
    }

    @Test
    fun `partial access granted navigates to main gallery`() = runTest {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )

        vm.onIntent(
            PermissionOnboardingIntent.PermissionResultReceived(
                snapshot = MediaPermissionSnapshot(
                    hasImages = false,
                    hasVideo = false,
                    hasPartialSelected = true,
                ),
                canRequestAgain = true,
            ),
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(MediaAccessLevel.PARTIAL, vm.uiState.value.accessLevel)
        assertFalse(vm.uiState.value.showSettingsFallback)
        assertEquals(PermissionOnboardingEffect.NavigateToMainGallery, vm.effects.first())
    }

    @Test
    fun `lifecycle refresh with full access emits navigation effect`() = runTest {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )

        vm.onIntent(
            PermissionOnboardingIntent.LifecyclePermissionRefreshed(
                snapshot = MediaPermissionSnapshot(
                    hasImages = true,
                    hasVideo = true,
                    hasPartialSelected = false,
                ),
            ),
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(MediaAccessLevel.FULL, vm.uiState.value.accessLevel)
        assertEquals(PermissionOnboardingEffect.NavigateToMainGallery, vm.effects.first())
    }
}
