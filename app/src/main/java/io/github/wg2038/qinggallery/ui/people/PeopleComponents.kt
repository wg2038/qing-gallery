package io.github.wg2038.qinggallery.ui.people

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.model.PersonCluster
import java.io.File

@Composable
internal fun FaceModelStatusCard(
    modelState: FaceModelState,
    indexedOcrCount: Int,
    detectedFaceMediaCount: Int,
    onDownloadClick: () -> Unit,
    onCancelDownloadClick: () -> Unit,
    onImportLocalClick: () -> Unit,
    onDeleteModelClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = QingIcons.Sparkle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.people_model_card_title),
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                    )
                    Text(
                        text = stringResource(
                            R.string.people_ai_stats_fmt,
                            indexedOcrCount,
                            detectedFaceMediaCount,
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (modelState) {
                FaceModelState.NotInstalled -> {
                    Text(
                        text = stringResource(R.string.people_model_setup_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onDownloadClick) {
                            Icon(QingIcons.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.people_model_download_btn))
                        }
                        OutlinedButton(onClick = onImportLocalClick) {
                            Icon(QingIcons.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.people_model_import_btn))
                        }
                    }
                }
                is FaceModelState.Downloading -> {
                    Text(
                        text = stringResource(
                            R.string.people_model_downloading_fmt,
                            modelState.mirrorLabel,
                            modelState.progressPercent,
                        ),
                        style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                    )
                    LinearProgressIndicator(
                        progress = { modelState.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = onCancelDownloadClick) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
                FaceModelState.Verifying -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.people_model_verifying),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                is FaceModelState.Ready -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = QingIcons.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "w600k_mbf.onnx · ${ExifFormatter.formatFileSize(modelState.fileSizeBytes)} · ${modelState.sha256Short}",
                                style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onDeleteModelClick) {
                            Icon(
                                imageVector = QingIcons.Delete,
                                contentDescription = stringResource(R.string.trash_delete_forever_action),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                is FaceModelState.Error -> {
                    Text(
                        text = stringResource(R.string.people_model_error_fmt, modelState.message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onDownloadClick) {
                            Text(stringResource(R.string.people_model_retry_btn))
                        }
                        OutlinedButton(onClick = onImportLocalClick) {
                            Text(stringResource(R.string.people_model_import_btn))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PersonClusterCard(
    person: PersonCluster,
    isMergeMode: Boolean,
    isMergeSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRenameClick: () -> Unit,
) {
    val context = LocalContext.current
    val avatarShape = QingExpressiveShapes.softCircle()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(QingShapeTokens.ThumbnailChip)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .aspectRatio(1f)
                .clip(avatarShape)
                .then(
                    if (isMergeSelected) {
                        Modifier.border(3.dp, MaterialTheme.colorScheme.primary, avatarShape)
                    } else {
                        Modifier
                    },
                ),
        ) {
            val thumbFile = person.coverFaceThumbPath?.let { File(it) }?.takeIf { it.exists() }
            if (thumbFile != null) {
                val req = remember(thumbFile.absolutePath) {
                    ImageRequest.Builder(context)
                        .data(thumbFile)
                        .crossfade(true)
                        .build()
                }
                AsyncImage(
                    model = req,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Face,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }

            if (isMergeMode) {
                Surface(
                    shape = CircleShape,
                    color = if (isMergeSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isMergeSelected) QingIcons.Check else QingIcons.UncheckedCircle,
                            contentDescription = null,
                            tint = if (isMergeSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = person.name ?: stringResource(R.string.people_unnamed_fmt, person.clusterId),
                style = MaterialTheme.typography.labelLarge.emphasized(),
                color = if (person.name.isNullOrBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!isMergeMode) {
                IconButton(onClick = onRenameClick, modifier = Modifier.size(22.dp)) {
                    Icon(
                        imageVector = QingIcons.Edit,
                        contentDescription = stringResource(R.string.action_rename),
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Text(
            text = person.faceCount.toString(),
            style = MaterialTheme.typography.labelSmall.tabularNumbers(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun PersonRenameDialog(
    cluster: PersonCluster,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var nameInput by remember(cluster.clusterId) { mutableStateOf(cluster.name.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.people_rename_title),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
            )
        },
        text = {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                label = { Text(stringResource(R.string.people_rename_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(nameInput) }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
