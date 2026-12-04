package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.AiRepository

/**
 * Google Photos-inspired M3E half-sheet presenting local EXIF parameters, coordinates,
 * Geocoder place label, file path, and one-tap copy/share/wallpaper actions.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExifInfoBottomSheet(
    metadata: ExifMetadata?,
    isLoading: Boolean,
    isImage: Boolean,
    onCopySummary: (ExifMetadata) -> Unit,
    onCopyPath: (String) -> Unit,
    onShareClick: () -> Unit,
    onSetWallpaperClick: () -> Unit,
    onDismiss: () -> Unit,
    currentMedia: MediaItem? = null,
    aiRepository: AiRepository? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = QingShapeTokens.SheetTop,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        if (isLoading || metadata == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center,
            ) {
                QingExpressiveLoadingIndicator(modifier = Modifier.size(36.dp))
            }
            return@ModalBottomSheet
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = metadata.dateTimeFormatted,
                    style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = metadata.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickActionPill(
                    icon = QingIcons.Copy,
                    label = stringResource(R.string.exif_copy_info),
                    onClick = { onCopySummary(metadata) },
                )
                QuickActionPill(
                    icon = QingIcons.Share,
                    label = stringResource(R.string.action_share),
                    onClick = onShareClick,
                )
                if (isImage) {
                    QuickActionPill(
                        icon = QingIcons.Wallpaper,
                        label = stringResource(R.string.exif_set_wallpaper),
                        onClick = onSetWallpaperClick,
                    )
                }
            }

            val cameraSpecs = listOfNotNull(
                metadata.apertureFormatted,
                metadata.shutterSpeedFormatted,
                metadata.isoFormatted,
                metadata.focalLengthFormatted,
            )
            if (metadata.cameraName != null || cameraSpecs.isNotEmpty()) {
                MetadataCard(
                    icon = QingIcons.Camera,
                    title = metadata.cameraName ?: stringResource(R.string.exif_camera_section),
                    extraContent = {
                        if (cameraSpecs.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                cameraSpecs.forEach { spec ->
                                    Surface(
                                        shape = QingShapeTokens.Pill,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = spec,
                                            style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }

            val dimensionLine = buildString {
                metadata.megapixelsText?.let {
                    append(it)
                    append("  ·  ")
                }
                append(metadata.resolutionText)
                append("  ·  ")
                append(metadata.fileSizeFormatted)
            }
            MetadataCard(
                icon = QingIcons.Photos,
                title = stringResource(R.string.exif_file_section),
                subtitle = "$dimensionLine\n${metadata.mimeType}",
            )

            if (metadata.coordinatesFormatted != null) {
                MetadataCard(
                    icon = QingIcons.Location,
                    title = metadata.resolvedLocation ?: stringResource(R.string.exif_location_section),
                    subtitle = metadata.coordinatesFormatted,
                    trailingAction = {
                        IconButton(onClick = { onCopyPath(metadata.coordinatesFormatted) }) {
                            Icon(
                                imageVector = QingIcons.Copy,
                                contentDescription = stringResource(R.string.exif_copy_info),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                )
            }

            MetadataCard(
                icon = QingIcons.Folder,
                title = stringResource(R.string.exif_path_section),
                subtitle = metadata.storagePathText,
                trailingAction = {
                    IconButton(onClick = { onCopyPath(metadata.storagePathText) }) {
                        Icon(
                            imageVector = QingIcons.Copy,
                            contentDescription = stringResource(R.string.exif_copy_path),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )

            if (isImage && currentMedia != null && aiRepository != null) {
                ViewerOcrCard(
                    media = currentMedia,
                    aiRepository = aiRepository,
                    onCopyRecognizedText = onCopyPath,
                )
            }
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .clip(QingShapeTokens.Pill)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.emphasized(),
            )
        }
    }
}

@Composable
private fun MetadataCard(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
) {
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = QingShapeTokens.ThumbnailChip,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                extraContent?.invoke()
            }
            trailingAction?.invoke()
        }
    }
}
