package io.github.wg2038.qinggallery.ui.about

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.ui.settings.SettingsActionRow
import io.github.wg2038.qinggallery.ui.settings.SettingsSectionHeader
import io.github.wg2038.qinggallery.ui.settings.SettingsSwitchRow
import kotlin.math.roundToInt

/**
 * Pure M3E secondary About screen combining dual-layer fluid hero showcase, GitHub author
 * spotlight (`wg2038`), segmented release/update delivery card, and Open-Source License viewer.
 */
@Composable
fun AboutScreen(
    viewModel: AboutViewModel,
    onNavigateBack: () -> Unit,
    onOpenUpdateLog: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.onIntent(AboutIntent.AutoCheckUpdatesChanged(true))
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is AboutEffect.LaunchIntent -> runCatching { context.startActivity(effect.intent) }
                is AboutEffect.OpenUrl -> openUrlExternal(context, effect.url)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = QingIcons.Back,
                        contentDescription = stringResource(R.string.viewer_back),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.about_title),
                    style = QingTextStyles.mainScreenTitle(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            item(key = "about_fluid_hero") {
                AboutFluidHeroCard()
            }

            item(key = "about_author_spotlight") {
                AboutAuthorSpotlightCard(
                    onOpenProfile = { openUrlExternal(context, QingRepoConfig.AUTHOR_PROFILE_URL) },
                    onOpenRepo = { openUrlExternal(context, QingRepoConfig.REPO_HTML_URL) },
                )
            }

            item(key = "section_delivery") {
                SettingsSectionHeader(stringResource(R.string.about_section_delivery))
            }

            item(key = "delivery_connected_card") {
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsActionRow(
                            icon = QingIcons.SystemUpdate,
                            title = stringResource(R.string.about_check_updates),
                            subtitle = resolveUpdateStatusText(state.installState),
                            trailing = {
                                if (state.installState is UpdateInstallState.Checking ||
                                    state.installState is UpdateInstallState.Downloading
                                ) {
                                    QingExpressiveLoadingIndicator(modifier = Modifier.size(22.dp))
                                } else {
                                    Icon(
                                        imageVector = QingIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            onClick = { viewModel.onIntent(AboutIntent.CheckUpdateClicked) },
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )

                        SettingsActionRow(
                            icon = QingIcons.NewReleases,
                            title = stringResource(R.string.about_update_log_title),
                            subtitle = stringResource(R.string.about_update_log_desc),
                            trailing = {
                                Icon(
                                    imageVector = QingIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = onOpenUpdateLog,
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )

                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            SettingsSwitchRow(
                                icon = QingIcons.Update,
                                title = stringResource(R.string.about_auto_update_toggle),
                                checked = state.autoCheckUpdates,
                                onCheckedChange = { enabled ->
                                    if (enabled && ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.onIntent(AboutIntent.AutoCheckUpdatesChanged(enabled))
                                    }
                                },
                            )
                        }

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        )

                        SettingsActionRow(
                            icon = QingIcons.Code,
                            title = stringResource(R.string.about_licenses_title),
                            subtitle = stringResource(R.string.about_licenses_desc),
                            trailing = {
                                Icon(
                                    imageVector = QingIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = { viewModel.onIntent(AboutIntent.OpenLicensesDialog) },
                        )
                    }
                }
            }
        }
    }

    if (state.showUpdateDialog) {
        UpdateAvailableDialog(
            installState = state.installState,
            needsPermissionGuidance = state.needsInstallPermissionGuidance,
            onDownloadClick = { viewModel.onIntent(AboutIntent.DownloadUpdateClicked) },
            onInstallClick = { viewModel.onIntent(AboutIntent.InstallReadyApkClicked) },
            onOpenPermissionSettings = { viewModel.onIntent(AboutIntent.RequestInstallPermissionSettings) },
            onOpenReleasePage = { url -> openUrlExternal(context, url) },
            onDismiss = { viewModel.onIntent(AboutIntent.DismissUpdateDialog) },
        )
    }

    if (state.showLicensesDialog) {
        AboutLicensesDialog(
            onViewOnlineLicense = { openUrlExternal(context, QingRepoConfig.LICENSE_URL) },
            onDismiss = { viewModel.onIntent(AboutIntent.CloseLicensesDialog) },
        )
    }
}

@Composable
private fun resolveUpdateStatusText(state: UpdateInstallState): String = when (state) {
    UpdateInstallState.Idle -> stringResource(R.string.about_update_status_idle)
    UpdateInstallState.Checking -> stringResource(R.string.about_update_status_checking)
    is UpdateInstallState.UpToDate -> stringResource(R.string.about_update_status_latest, state.currentVersion)
    is UpdateInstallState.UpdateAvailable -> stringResource(
        R.string.about_update_status_available,
        state.release.tagName,
    )
    is UpdateInstallState.Downloading -> stringResource(
        R.string.about_update_status_downloading,
        (state.progress * 100f).roundToInt().coerceIn(0, 100),
    )
    is UpdateInstallState.ReadyToInstall -> stringResource(
        R.string.about_update_status_ready,
        state.release.tagName,
    )
    is UpdateInstallState.Error -> stringResource(R.string.about_update_status_error, state.message)
}

internal fun openUrlExternal(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
