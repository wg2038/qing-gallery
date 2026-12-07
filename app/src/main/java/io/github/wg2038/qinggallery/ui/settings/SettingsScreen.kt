package io.github.wg2038.qinggallery.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog

private val SectionSpacingModifier = Modifier.padding(top = 8.dp, bottom = 8.dp)

/**
 * Streamlined Material 3 Expressive Settings screen organized into 4 clean segmented groups:
 * 1. Appearance & Theme (6 items, single-row 6-palette swatch bar)
 * 2. Video Playback (2 items)
 * 3. Privacy & Library (EXIF strip, App Lock, conditional Biometric/Timeout, PIN, Safe Folder, Hidden, Trash Retention)
 * 4. About (minimal single-row entry)
 *
 * The route host wraps this screen in `QingPredictiveBackRouteContainer`, so [onNavigateBack] runs the
 * shared M3E card-out choreography (scale to 90% + 28dp corner + scrim) for both the top bar button
 * and the system predictive back gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenLockedVault: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAbout: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.ShowMessage -> {
                    val msg = resources.resolveUiMessage(
                        resId = effect.messageRes,
                        arg = effect.arg,
                        isPlural = effect.isPlural,
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val currentLanguage = remember(configuration) { QingAppLanguage.current(context) }
    val canBiometric = remember(context) { BiometricAuthHelper.canUseBiometric(context) }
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
        LazyColumn(
            contentPadding = edgeToEdgeListPadding(innerPadding, top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(SettingsGroupItemGap),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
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
                onDynamicColorChanged = { viewModel.onIntent(SettingsIntent.DynamicColorChanged(it)) },
                onThemeModeChanged = { viewModel.onIntent(SettingsIntent.ThemeModeChanged(it)) },
                onPaletteSelected = { viewModel.onIntent(SettingsIntent.PaletteSelected(it)) },
                onAmoledChanged = { viewModel.onIntent(SettingsIntent.AmoledChanged(it)) },
                onUseSystemFontChanged = { viewModel.onIntent(SettingsIntent.UseSystemFontChanged(it)) },
                onLanguageSelected = { targetLang ->
                    if (targetLang != currentLanguage) {
                        QingAppLanguage.apply(context, targetLang)
                    }
                },
            )

            item(key = "section_playback") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_playback),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_playback") {
                SettingsSegmentedGroup {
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
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_privacy") {
                SettingsPrivacyAndLibraryGroup(
                    privacy = state.privacySettings,
                    canUseBiometric = canBiometric,
                    stripExifOnShare = state.settings.stripExifOnShare,
                    trashRetentionDays = state.settings.trashRetentionDays,
                    onStripExifOnShareChanged = { viewModel.onIntent(SettingsIntent.StripExifOnShareChanged(it)) },
                    onAppLockToggle = { viewModel.onIntent(SettingsIntent.AppLockChanged(it)) },
                    onBiometricToggle = { viewModel.onIntent(SettingsIntent.BiometricChanged(it)) },
                    onTimeoutSelected = { viewModel.onIntent(SettingsIntent.AppLockTimeoutSelected(it)) },
                    onSetupOrChangePinClick = { viewModel.onIntent(SettingsIntent.OpenPinSetupDialog) },
                    onOpenLockedVaultClick = onOpenLockedVault,
                    onManageHiddenClick = { viewModel.onIntent(SettingsIntent.OpenHiddenSheet) },
                    onTrashRetentionSelected = { viewModel.onIntent(SettingsIntent.TrashRetentionSelected(it)) },
                )
            }

            item(key = "section_about") {
                SettingsSectionHeader(
                    text = stringResource(R.string.about_title),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_about") {
                SettingsSegmentedGroup {
                    item(key = "about_entry") { shape ->
                        AboutQingCard(
                            shape = shape,
                            onClick = onOpenAbout,
                        )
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
            isChangingExisting = state.privacySettings.hasPin,
            onPinConfirmed = { pin -> viewModel.onIntent(SettingsIntent.SavePin(pin)) },
            onDismiss = { viewModel.onIntent(SettingsIntent.ClosePinSetupDialog) },
        )
    }
}
