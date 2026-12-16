@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.update.UpdateInstallState
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import kotlin.math.roundToInt

@Composable
internal fun UpdateAvailableDialog(
    installState: UpdateInstallState,
    needsPermissionGuidance: Boolean,
    onDownloadClick: () -> Unit,
    onInstallClick: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val release = when (installState) {
        is UpdateInstallState.UpdateAvailable -> installState.release
        is UpdateInstallState.Downloading -> installState.release
        is UpdateInstallState.ReadyToInstall -> installState.release
        is UpdateInstallState.Error -> installState.release ?: return
        else -> return
    }
    val apkAsset = when (installState) {
        is UpdateInstallState.UpdateAvailable -> installState.apkAsset
        is UpdateInstallState.Downloading -> installState.asset
        is UpdateInstallState.Error -> installState.apkAsset
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = QingIcons.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.update_dialog_title),
                    style = MaterialTheme.typography.headlineSmall.emphasized(),
                )
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Text(
                        text = stringResource(
                            R.string.update_dialog_version_fmt,
                            formatSoftwareVersionLabel(BuildConfig.VERSION_NAME),
                            formatSoftwareVersionLabel(release.tagName),
                        ),
                        style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (apkAsset != null && apkAsset.sizeBytes > 0L) {
                    Text(
                        text = stringResource(
                            R.string.update_dialog_size_fmt,
                            ExifFormatter.formatFileSize(apkAsset.sizeBytes),
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Surface(
                    shape = QingShapeTokens.ThumbnailChip,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp),
                ) {
                    Text(
                        text = release.body.ifBlank { stringResource(R.string.update_dialog_no_notes) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }

                when (installState) {
                    is UpdateInstallState.UpdateAvailable -> {
                        if (apkAsset == null) {
                            Text(
                                text = stringResource(R.string.update_dialog_no_apk),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    is UpdateInstallState.Downloading -> {
                        val pct = (installState.progress * 100f).roundToInt().coerceIn(0, 100)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearWavyProgressIndicator(
                                progress = { installState.progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(R.string.update_dialog_downloading_fmt, pct),
                                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    is UpdateInstallState.ReadyToInstall -> {
                        if (needsPermissionGuidance) {
                            Surface(
                                shape = QingShapeTokens.ThumbnailChip,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ) {
                                Text(
                                    text = stringResource(R.string.update_install_perm_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }

                    is UpdateInstallState.Error -> {
                        val errorSpec = resolveUpdateErrorTextSpec(installState)
                        val errorText = if (errorSpec.formatArgs.isEmpty()) {
                            stringResource(errorSpec.resId)
                        } else {
                            stringResource(errorSpec.resId, *errorSpec.formatArgs.toTypedArray())
                        }
                        Surface(
                            shape = QingShapeTokens.ThumbnailChip,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = errorText,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    UpdateInstallState.Idle,
                    UpdateInstallState.Checking,
                    is UpdateInstallState.UpToDate,
                    UpdateInstallState.NoReleases,
                    UpdateInstallState.CheckFailed -> Unit
                }
            }
        },
        confirmButton = {
            when (installState) {
                is UpdateInstallState.UpdateAvailable -> {
                    if (apkAsset != null) {
                        Button(onClick = onDownloadClick, shape = QingShapeTokens.Pill) {
                            Icon(QingIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.update_dialog_download))
                        }
                    } else {
                        Button(
                            onClick = { onOpenReleasePage(release.htmlUrl) },
                            shape = QingShapeTokens.Pill,
                        ) {
                            Text(stringResource(R.string.update_dialog_open_release))
                        }
                    }
                }

                is UpdateInstallState.ReadyToInstall -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (needsPermissionGuidance) {
                            FilledTonalButton(
                                onClick = onOpenPermissionSettings,
                                shape = QingShapeTokens.Pill,
                            ) {
                                Text(stringResource(R.string.update_install_perm_action))
                            }
                        }
                        Button(onClick = onInstallClick, shape = QingShapeTokens.Pill) {
                            Text(stringResource(R.string.update_dialog_install))
                        }
                    }
                }

                is UpdateInstallState.Error -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (release.htmlUrl.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { onOpenReleasePage(release.htmlUrl) },
                                shape = QingShapeTokens.Pill,
                            ) {
                                Text(stringResource(R.string.update_dialog_open_release))
                            }
                        }
                        if (apkAsset != null) {
                            Button(onClick = onDownloadClick, shape = QingShapeTokens.Pill) {
                                Text(stringResource(R.string.update_dialog_retry))
                            }
                        }
                    }
                }

                else -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
