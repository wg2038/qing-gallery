package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.security.PinVerifyDialog

private val SectionSpacingModifier = Modifier.padding(top = 8.dp, bottom = 8.dp)

/** Keeps the single-column settings layout readable on wide phones and tablets. */
private val SettingsContentMaxWidth = 600.dp

/**
 * Streamlined Material 3 Expressive Settings screen organized into 4 clean segmented groups:
 * 1. Appearance & Theme (6 items, single-row 6-palette swatch bar)
 * 2. Video Playback (2 items)
 * 3. Privacy & Library (EXIF strip, App Lock, conditional Biometric/Timeout, Hidden, Trash Retention)
 * 4. About (minimal single-row entry)
 *
 * The route host wraps this screen in `QingPredictiveBackRouteContainer`, so [onNavigateBack] runs the
 * shared M3E card-out choreography (scale to 90% + 28dp corner + scrim) for both the top bar button
 * and the system predictive back gesture.
 *
 * Everything the first frame needs comes from the view model: the locale and biometric probes are
 * resolved off the composition thread so entering the route never blocks on Binder calls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAbout: () -> Unit = {},
    hasUpdateBadge: Boolean = false,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // The activity handles locale configuration changes in place, so this view model (and its
    // cached appLanguage) survives a language switch — including one made from system settings
    // while the app was backgrounded. Re-resolve on resume (skipping the registration replay,
    // which the view model init already covered) so the selected segment can never go stale.
    DisposableEffect(lifecycleOwner) {
        var hasSkippedInitialResume = false
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            if (!hasSkippedInitialResume) {
                hasSkippedInitialResume = true
                return@LifecycleEventObserver
            }
            viewModel.onIntent(SettingsIntent.RefreshAppLanguage)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val currentLanguage = state.appLanguage
    val canBiometric = state.canUseBiometric
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            SettingsTopBar(
                onNavigateBack = onNavigateBack,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        val isDarkThemeActive = when (state.settings.themeConfig.themeMode) {
            QingThemeMode.DARK -> true
            QingThemeMode.LIGHT -> false
            QingThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
        LazyColumn(
            contentPadding = edgeToEdgeListPadding(innerPadding, top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsGroupItemGap),
            modifier = Modifier
                .widthIn(max = SettingsContentMaxWidth)
                .fillMaxSize(),
        ) {
            item(key = "section_appearance") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_appearance),
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            settingsAppearanceGroupItems(
                theme = state.settings.themeConfig,
                selectedLanguage = currentLanguage,
                showAmoledOption = isDarkThemeActive,
                onDynamicColorChanged = { viewModel.onIntent(SettingsIntent.DynamicColorChanged(it)) },
                onThemeModeChanged = { viewModel.onIntent(SettingsIntent.ThemeModeChanged(it)) },
                onPaletteSelected = { viewModel.onIntent(SettingsIntent.PaletteSelected(it)) },
                onAmoledChanged = { viewModel.onIntent(SettingsIntent.AmoledChanged(it)) },
                onUseSystemFontChanged = { viewModel.onIntent(SettingsIntent.UseSystemFontChanged(it)) },
                onLanguageSelected = { targetLang ->
                    if (targetLang != currentLanguage) {
                        // Update the UI state first: the system locale change recomposes in place
                        // (no activity recreation), so without this the selected segment and the
                        // guard above would keep using the pre-switch language forever.
                        viewModel.onIntent(SettingsIntent.LanguageChanged(targetLang))
                        QingAppLanguage.apply(context, targetLang)
                    }
                },
            )

            item(key = "section_playback") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_playback),
                    modifier = SectionSpacingModifier.animateItem(),
                )
            }

            item(key = "group_playback") {
                SettingsSegmentedGroup(modifier = Modifier.animateItem()) {
                    item(key = "playback_muted") { shape ->
                        SettingsSwitchCard(
                            shape = shape,
                            icon = QingIcons.VolumeOff,
                            title = stringResource(R.string.settings_video_muted),
                            checked = state.settings.videoDefaultMuted,
                            onCheckedChange = { viewModel.onIntent(SettingsIntent.VideoMutedChanged(it)) },
                        )
                    }
                    item(key = "playback_autoplay") { shape ->
                        SettingsSwitchCard(
                            shape = shape,
                            icon = QingIcons.Play,
                            title = stringResource(R.string.settings_video_autoplay),
                            checked = state.settings.videoAutoPlay,
                            onCheckedChange = { viewModel.onIntent(SettingsIntent.VideoAutoPlayChanged(it)) },
                        )
                    }
                }
            }

            item(key = "section_privacy") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_privacy),
                    modifier = SectionSpacingModifier.animateItem(),
                )
            }

            item(key = "group_privacy") {
                Box(modifier = Modifier.animateItem()) {
                    SettingsPrivacyAndLibraryGroup(
                        privacy = state.privacySettings,
                        canUseBiometric = canBiometric,
                        stripExifOnShare = state.settings.stripExifOnShare,
                        trashRetentionDays = state.settings.trashRetentionDays,
                        onStripExifOnShareChanged = { viewModel.onIntent(SettingsIntent.StripExifOnShareChanged(it)) },
                        onAppLockToggle = { viewModel.onIntent(SettingsIntent.AppLockChanged(it)) },
                        onBiometricToggle = { viewModel.onIntent(SettingsIntent.BiometricChanged(it)) },
                        onTimeoutSelected = { viewModel.onIntent(SettingsIntent.AppLockTimeoutSelected(it)) },
                        onManageHiddenClick = { viewModel.onIntent(SettingsIntent.OpenHiddenSheet) },
                        onTrashRetentionSelected = { viewModel.onIntent(SettingsIntent.TrashRetentionSelected(it)) },
                    )
                }
            }

            item(key = "section_about") {
                SettingsSectionHeader(
                    text = stringResource(R.string.about_title),
                    modifier = SectionSpacingModifier.animateItem(),
                )
            }

            item(key = "group_about") {
                SettingsSegmentedGroup(modifier = Modifier.animateItem()) {
                    item(key = "about_entry") { shape ->
                        AboutQingCard(
                            shape = shape,
                            showUpdateBadge = hasUpdateBadge,
                            onClick = onOpenAbout,
                        )
                    }
                }
            }
        }
        }
    }

    if (state.showHiddenSheet) {
        HiddenFoldersSheet(
            hiddenAlbums = state.hiddenAlbums,
            onUnhide = { id -> viewModel.onIntent(SettingsIntent.UnhideBucket(id)) },
            onDismiss = { viewModel.onIntent(SettingsIntent.CloseHiddenSheet) },
        )
    }

    if (state.showPinSetupDialog) {
        PinSetupDialog(
            onPinConfirmed = { pin -> viewModel.onIntent(SettingsIntent.SavePin(pin)) },
            onDismiss = { viewModel.onIntent(SettingsIntent.ClosePinSetupDialog) },
        )
    }

    if (state.pendingAuthAction != null) {
        PinVerifyDialog(
            biometricEnabled = state.privacySettings.biometricEnabled &&
                state.canUseBiometric &&
                state.pendingAuthAction != SettingsAuthAction.EnableBiometric,
            pinAttemptState = viewModel.pinAttemptState,
            onVerifyPin = { pin -> viewModel.verifySensitiveActionPin(pin) },
            onReanchorLockout = { viewModel.reanchorPinLockout() },
            onVerified = { viewModel.onIntent(SettingsIntent.AuthVerified) },
            onDismiss = { viewModel.onIntent(SettingsIntent.DismissAuthPrompt) },
        )
    }
}
