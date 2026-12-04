package io.github.wg2038.qinggallery.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog

/**
 * Clean M3E Settings & About screen organizing dynamic theme, grid density,
 * video playback defaults, privacy & app lock, hidden folders, cache cleanup, and brand card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPeopleDirectory: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val exportConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) viewModel.onIntent(SettingsIntent.ExportConfigToUri(uri))
    }

    val importConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.onIntent(SettingsIntent.ImportConfigFromUri(uri))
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            SettingsTopBar(onNavigateBack = onNavigateBack)
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            item(key = "section_appearance") {
                SettingsSectionHeader(stringResource(R.string.settings_section_appearance))
            }

            item(key = "theme_controls") {
                val theme = state.settings.themeConfig
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        SettingsSwitchRow(
                            icon = QingIcons.Sparkle,
                            title = stringResource(R.string.theme_dynamic_color),
                            checked = theme.useDynamicColor,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.DynamicColorChanged(it))
                            },
                        )

                        val modeOptions = listOf(
                            QingThemeMode.SYSTEM to R.string.theme_mode_system,
                            QingThemeMode.LIGHT to R.string.theme_mode_light,
                            QingThemeMode.DARK to R.string.theme_mode_dark,
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            modeOptions.forEachIndexed { idx, (mode, labelRes) ->
                                SegmentedButton(
                                    selected = theme.themeMode == mode,
                                    onClick = { viewModel.onIntent(SettingsIntent.ThemeModeChanged(mode)) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, modeOptions.size),
                                ) {
                                    Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }

                        SettingsSwitchRow(
                            icon = QingIcons.Amoled,
                            title = stringResource(R.string.theme_amoled_black),
                            checked = theme.amoledPureBlack,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.AmoledChanged(it))
                            },
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QingSeedPalette.entries.forEach { palette ->
                                val selected = !theme.useDynamicColor && theme.palette == palette
                                SettingsPaletteChip(
                                    palette = palette,
                                    selected = selected,
                                    onClick = { viewModel.onIntent(SettingsIntent.PaletteSelected(palette)) },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "section_browsing") {
                SettingsSectionHeader(stringResource(R.string.settings_section_browsing))
            }

            item(key = "grid_density") {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_default_density),
                            style = MaterialTheme.typography.titleSmall.emphasized(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val densityOptions = listOf(
                            GridDensityMode.STANDARD_3 to R.string.timeline_density_3,
                            GridDensityMode.COMPACT_4 to R.string.timeline_density_4,
                            GridDensityMode.MONTHLY_5 to R.string.timeline_density_5,
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            densityOptions.forEachIndexed { idx, (density, labelRes) ->
                                SegmentedButton(
                                    selected = state.settings.gridDensityMode == density,
                                    onClick = { viewModel.onIntent(SettingsIntent.GridDensitySelected(density)) },
                                    shape = SegmentedButtonDefaults.itemShape(idx, densityOptions.size),
                                ) {
                                    Text(stringResource(labelRes), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        SettingsSwitchRow(
                            icon = QingIcons.Stack,
                            title = stringResource(R.string.settings_stack_similar),
                            checked = state.settings.stackSimilarPhotos,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.StackSimilarChanged(it))
                            },
                        )

                        SettingsSwitchRow(
                            icon = QingIcons.Shield,
                            title = stringResource(R.string.settings_strip_exif_share),
                            checked = state.settings.stripExifOnShare,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.StripExifOnShareChanged(it))
                            },
                        )
                    }
                }
            }

            item(key = "trash_retention") {
                TrashRetentionCard(
                    selectedDays = state.settings.trashRetentionDays,
                    onSelectDays = { days ->
                        viewModel.onIntent(SettingsIntent.TrashRetentionSelected(days))
                    },
                )
            }

            item(key = "section_playback") {
                SettingsSectionHeader(stringResource(R.string.settings_section_playback))
            }

            item(key = "video_prefs") {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SettingsSwitchRow(
                            icon = QingIcons.VolumeOff,
                            title = stringResource(R.string.settings_video_muted),
                            checked = state.settings.videoDefaultMuted,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.VideoMutedChanged(it))
                            },
                        )
                        SettingsSwitchRow(
                            icon = QingIcons.Play,
                            title = stringResource(R.string.settings_video_autoplay),
                            checked = state.settings.videoAutoPlay,
                            onCheckedChange = {
                                viewModel.onIntent(SettingsIntent.VideoAutoPlayChanged(it))
                            },
                        )
                    }
                }
            }

            item(key = "section_library") {
                SettingsSectionHeader(stringResource(R.string.settings_section_library))
            }

            item(key = "privacy_security_card") {
                val canBiometric = androidx.compose.runtime.remember(context) {
                    BiometricAuthHelper.canUseBiometric(context)
                }
                PrivacySecuritySettingsCard(
                    privacy = state.privacySettings,
                    canUseBiometric = canBiometric,
                    onAppLockToggle = { viewModel.onIntent(SettingsIntent.AppLockChanged(it)) },
                    onBiometricToggle = { viewModel.onIntent(SettingsIntent.BiometricChanged(it)) },
                    onTimeoutSelected = { viewModel.onIntent(SettingsIntent.AppLockTimeoutSelected(it)) },
                    onBlockScreenshotsToggle = {
                        viewModel.onIntent(SettingsIntent.BlockScreenshotsChanged(it))
                    },
                    onSetupOrChangePinClick = { viewModel.onIntent(SettingsIntent.OpenPinSetupDialog) },
                    onOpenLockedVaultClick = onOpenLockedVault,
                )
            }

            item(key = "local_ai_card") {
                SettingsLocalAiCard(
                    settings = state.settings,
                    onAiEnabledToggle = { viewModel.onIntent(SettingsIntent.LocalAiEnabledChanged(it)) },
                    onAiChargingToggle = { viewModel.onIntent(SettingsIntent.AiRequireChargingChanged(it)) },
                    onOpenPeopleClick = onOpenPeopleDirectory,
                    onReindexAiClick = { viewModel.onIntent(SettingsIntent.ReindexAiClicked) },
                )
            }

            item(key = "backup_restore_card") {
                SettingsBackupCard(
                    onExportConfigClick = { exportConfigLauncher.launch("qing_gallery_config.json") },
                    onImportConfigClick = { importConfigLauncher.launch(arrayOf("application/json", "*/*")) },
                )
            }

            item(key = "library_actions") {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        SettingsActionRow(
                            icon = QingIcons.VisibilityOff,
                            title = stringResource(R.string.settings_manage_hidden),
                            subtitle = stringResource(
                                R.string.settings_manage_hidden_desc,
                                state.hiddenAlbums.size,
                            ),
                            onClick = { viewModel.onIntent(SettingsIntent.OpenHiddenSheet) },
                        )
                        SettingsActionRow(
                            icon = QingIcons.Refresh,
                            title = stringResource(R.string.settings_rescan_media),
                            subtitle = stringResource(R.string.settings_rescan_desc),
                            trailing = {
                                if (state.isRescanning) {
                                    QingExpressiveLoadingIndicator(modifier = Modifier.size(22.dp))
                                }
                            },
                            onClick = { viewModel.onIntent(SettingsIntent.RescanMediaClicked) },
                        )
                    }
                }
            }

            item(key = "section_storage") {
                SettingsSectionHeader(stringResource(R.string.settings_section_storage))
            }

            item(key = "cache_card") {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = QingIcons.Storage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_image_cache),
                                style = MaterialTheme.typography.titleSmall.emphasized(),
                            )
                            Text(
                                text = ExifFormatter.formatFileSize(state.cacheSizeBytes),
                                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { viewModel.onIntent(SettingsIntent.ClearCacheClicked) },
                        ) {
                            Icon(
                                imageVector = QingIcons.CleanCache,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_clear_cache))
                        }
                    }
                }
            }

            item(key = "about_card") {
                AboutQingCard()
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
