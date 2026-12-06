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
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog

private val DensityLabels = mapOf(
    GridDensityMode.STANDARD_3 to R.string.timeline_density_3,
    GridDensityMode.COMPACT_4 to R.string.timeline_density_4,
    GridDensityMode.MONTHLY_5 to R.string.timeline_density_5,
)

private val RetentionLabels = mapOf(
    15 to R.string.trash_retention_15d,
    30 to R.string.trash_retention_30d,
    60 to R.string.trash_retention_60d,
)

private val SectionSpacingModifier = Modifier.padding(top = 8.dp, bottom = 8.dp)

/**
 * Pure Material 3 Expressive Settings screen featuring collapsible LargeTopAppBar,
 * segmented `surfaceContainer` card groups, morphing connected button groups, and circular swatches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onIntent(SettingsIntent.RefreshManageMediaPermission)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.ShowMessage -> {
                    val msg = if (effect.arg != null) {
                        resources.getString(effect.messageRes, effect.arg)
                    } else {
                        resources.getString(effect.messageRes)
                    }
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

            item(key = "section_browsing") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_browsing),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_browsing") {
                SettingsSegmentedGroup {
                    item { shape ->
                        SettingsChoiceCard(
                            shape = shape,
                            icon = QingIcons.GridView,
                            title = stringResource(R.string.settings_default_density),
                            options = GridDensityMode.entries,
                            selectedOption = state.settings.gridDensityMode,
                            onOptionSelected = { viewModel.onIntent(SettingsIntent.GridDensitySelected(it)) },
                            labelOf = { density -> stringResource(DensityLabels.getValue(density)) },
                        )
                    }
                    item { shape ->
                        SettingsSwitchCard(
                            shape = shape,
                            icon = QingIcons.Stack,
                            title = stringResource(R.string.settings_stack_similar),
                            checked = state.settings.stackSimilarPhotos,
                            onCheckedChange = { viewModel.onIntent(SettingsIntent.StackSimilarChanged(it)) },
                        )
                    }
                    item { shape ->
                        SettingsSwitchCard(
                            shape = shape,
                            icon = QingIcons.Shield,
                            title = stringResource(R.string.settings_strip_exif_share),
                            checked = state.settings.stripExifOnShare,
                            onCheckedChange = { viewModel.onIntent(SettingsIntent.StripExifOnShareChanged(it)) },
                        )
                    }
                }
            }

            item(key = "section_playback") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_playback),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_playback") {
                SettingsSegmentedGroup {
                    item { shape ->
                        SettingsSwitchCard(
                            shape = shape,
                            icon = QingIcons.VolumeOff,
                            title = stringResource(R.string.settings_video_muted),
                            checked = state.settings.videoDefaultMuted,
                            onCheckedChange = { viewModel.onIntent(SettingsIntent.VideoMutedChanged(it)) },
                        )
                    }
                    item { shape ->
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
                SettingsPrivacyGroup(
                    privacy = state.privacySettings,
                    canUseBiometric = canBiometric,
                    canManageMedia = state.canManageMedia,
                    onManageMediaClick = { SystemMediaRequests.launchManageMediaSettings(context) },
                    onAppLockToggle = { viewModel.onIntent(SettingsIntent.AppLockChanged(it)) },
                    onBiometricToggle = { viewModel.onIntent(SettingsIntent.BiometricChanged(it)) },
                    onTimeoutSelected = { viewModel.onIntent(SettingsIntent.AppLockTimeoutSelected(it)) },
                    onSetupOrChangePinClick = { viewModel.onIntent(SettingsIntent.OpenPinSetupDialog) },
                    onOpenLockedVaultClick = onOpenLockedVault,
                )
            }

            item(key = "section_library") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_library),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_library") {
                SettingsSegmentedGroup {
                    item { shape ->
                        SettingsActionCard(
                            shape = shape,
                            icon = QingIcons.VisibilityOff,
                            title = stringResource(R.string.settings_manage_hidden),
                            subtitle = stringResource(R.string.settings_manage_hidden_desc, state.hiddenAlbums.size),
                            onClick = { viewModel.onIntent(SettingsIntent.OpenHiddenSheet) },
                        )
                    }
                    item { shape ->
                        SettingsButtonActionCard(
                            shape = shape,
                            icon = QingIcons.Refresh,
                            title = stringResource(R.string.settings_rescan_media),
                            subtitle = stringResource(R.string.settings_rescan_desc),
                            buttonText = stringResource(R.string.settings_rescan_action),
                            buttonIcon = QingIcons.Refresh,
                            onButtonClick = { viewModel.onIntent(SettingsIntent.RescanMediaClicked) },
                            isLoading = state.isRescanning,
                        )
                    }
                }
            }

            item(key = "section_storage") {
                SettingsSectionHeader(
                    text = stringResource(R.string.settings_section_storage),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_storage") {
                SettingsSegmentedGroup {
                    item { shape ->
                        SettingsChoiceCard(
                            shape = shape,
                            icon = QingIcons.Restore,
                            title = stringResource(R.string.settings_trash_retention),
                            options = listOf(15, 30, 60),
                            selectedOption = normalizeTrashRetentionOption(state.settings.trashRetentionDays),
                            onOptionSelected = { viewModel.onIntent(SettingsIntent.TrashRetentionSelected(it)) },
                            labelOf = { days -> stringResource(RetentionLabels.getValue(days)) },
                        )
                    }
                    item { shape ->
                        SettingsButtonActionCard(
                            shape = shape,
                            icon = QingIcons.Storage,
                            title = stringResource(R.string.settings_image_cache),
                            subtitle = ExifFormatter.formatFileSize(state.cacheSizeBytes),
                            buttonText = stringResource(R.string.settings_clear_cache),
                            buttonIcon = QingIcons.CleanCache,
                            onButtonClick = { viewModel.onIntent(SettingsIntent.ClearCacheClicked) },
                        )
                    }
                }
            }

            item(key = "section_about") {
                SettingsSectionHeader(
                    text = stringResource(R.string.about_title),
                    modifier = SectionSpacingModifier,
                )
            }

            item(key = "group_about") {
                SettingsSegmentedGroup {
                    item { shape ->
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
