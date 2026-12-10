package io.github.wg2038.qinggallery.ui.onboarding

import io.github.wg2038.qinggallery.core.permission.MediaAccessLevel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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

    @Test
    fun `denied lifecycle refresh preserves settings fallback and re-grant navigates again`() = runTest(testDispatcher) {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )
        val emitted = mutableListOf<PermissionOnboardingEffect>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testDispatcher.scheduler)) {
            vm.effects.collect { emitted.add(it) }
        }
        val denied = MediaPermissionSnapshot(
            hasImages = false,
            hasVideo = false,
            hasPartialSelected = false,
        )
        val full = MediaPermissionSnapshot(
            hasImages = true,
            hasVideo = true,
            hasPartialSelected = false,
        )

        // User denied without rationale: settings fallback engages.
        vm.onIntent(
            PermissionOnboardingIntent.PermissionResultReceived(
                snapshot = denied,
                canRequestAgain = false,
            ),
        )
        assertTrue(vm.uiState.value.showSettingsFallback)

        // A later lifecycle refresh that still finds DENIED must not erase it.
        vm.onIntent(PermissionOnboardingIntent.LifecyclePermissionRefreshed(snapshot = denied))
        assertTrue(vm.uiState.value.showSettingsFallback)

        // Grant, revoke, grant again: the one-shot latch resets on DENIED, so
        // the second grant navigates instead of dead-ending on onboarding.
        vm.onIntent(PermissionOnboardingIntent.LifecyclePermissionRefreshed(snapshot = full))
        vm.onIntent(PermissionOnboardingIntent.LifecyclePermissionRefreshed(snapshot = denied))
        vm.onIntent(PermissionOnboardingIntent.LifecyclePermissionRefreshed(snapshot = full))
        advanceUntilIdle()
        collector.cancel()

        assertEquals(
            listOf(
                PermissionOnboardingEffect.NavigateToMainGallery,
                PermissionOnboardingEffect.NavigateToMainGallery,
            ),
            emitted,
        )
    }

    @Test
    fun `granted access emits navigation effect at most once across permission result and resume`() = runTest(testDispatcher) {
        val vm = PermissionOnboardingViewModel(
            initialSnapshot = MediaPermissionSnapshot(
                hasImages = false,
                hasVideo = false,
                hasPartialSelected = false,
            ),
        )
        val emitted = mutableListOf<PermissionOnboardingEffect>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testDispatcher.scheduler)) {
            vm.effects.collect { emitted.add(it) }
        }

        val fullSnapshot = MediaPermissionSnapshot(
            hasImages = true,
            hasVideo = true,
            hasPartialSelected = false,
        )
        vm.onIntent(
            PermissionOnboardingIntent.PermissionResultReceived(
                snapshot = fullSnapshot,
                canRequestAgain = true,
            ),
        )
        vm.onIntent(
            PermissionOnboardingIntent.LifecyclePermissionRefreshed(
                snapshot = fullSnapshot,
            ),
        )
        advanceUntilIdle()
        collector.cancel()

        assertEquals(listOf(PermissionOnboardingEffect.NavigateToMainGallery), emitted)
    }
}
