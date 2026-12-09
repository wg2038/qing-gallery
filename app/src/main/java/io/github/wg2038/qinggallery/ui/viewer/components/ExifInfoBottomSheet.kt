@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedCard
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedGroup
import java.util.Locale

private val CompactIconBadgeShape = RoundedCornerShape(10.dp)

/**
 * Compact M3E metadata bottom sheet displaying capture timestamp, filename & format badge,
 * and segmented EXIF/file/location/path cards.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExifInfoBottomSheet(
    metadata: ExifMetadata?,
    isLoading: Boolean,
    onCopyPath: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The app-wide Expressive motion scheme overshoots and trails on sheet enter/exit, which makes
    // the drawer bounce and leaves gestures unresponsive until the spring settles. Sheet transitions
    // use the standard (critically damped) scheme instead so the drawer lands in one quick, bounce
    // free motion and can be dismissed again immediately, even while it is still opening.
    MaterialExpressiveTheme(motionScheme = MotionScheme.standard()) {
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
                        .height(160.dp)
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    QingMorphingIndicator(modifier = Modifier.size(36.dp))
                }
                return@ModalBottomSheet
            }

            val formatBadge = remember(metadata.mimeType, metadata.displayName) {
                ExifFormatter.formatMediaBadge(metadata.mimeType, metadata.displayName)
            }
            val cameraSpecs = remember(metadata) {
                listOfNotNull(
                    metadata.apertureFormatted,
                    metadata.shutterSpeedFormatted?.replace(" s", "s"),
                    metadata.isoFormatted,
                    metadata.focalLengthFormatted,
                )
            }
            val locationLocale = LocalConfiguration.current.locales.get(0) ?: Locale.getDefault()
            val displayLocation = remember(metadata.resolvedLocation, locationLocale) {
                LocationNormalizer.formatForDisplay(metadata.resolvedLocation, locationLocale)
            }
            val dimensionLine = remember(metadata) {
                listOfNotNull(
                    metadata.megapixelsText,
                    metadata.resolutionText.takeIf { it.isNotBlank() && it != "—" },
                    metadata.fileSizeFormatted.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifEmpty { metadata.resolutionText }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
            ) {
                Text(
                    text = metadata.dateTimeFormatted,
                    style = MaterialTheme.typography.titleLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = metadata.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (formatBadge.isNotEmpty() && !(metadata.isRaw && formatBadge == "RAW")) {
                            HeaderToneBadge(
                                text = formatBadge,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (metadata.isRaw) {
                            HeaderToneBadge(
                                text = stringResource(R.string.badge_raw),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        if (metadata.isUltraHdr) {
                            HeaderToneBadge(
                                text = stringResource(R.string.badge_ultra_hdr),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                SettingsSegmentedGroup {
                    if (metadata.cameraName != null || cameraSpecs.isNotEmpty()) {
                        item { shape ->
                            CameraSpecsSegmentedCard(
                                shape = shape,
                                cameraName = metadata.cameraName ?: stringResource(R.string.exif_camera_section),
                                cameraSpecs = cameraSpecs,
                            )
                        }
                    }

                    item { shape ->
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = QingIcons.Photos,
                            title = dimensionLine,
                            titleTabular = true,
                            singleLineTitle = true,
                        )
                    }

                    // No coordinates means there is nothing to say: keep the row out entirely.
                    if (metadata.coordinatesFormatted != null) {
                        item { shape ->
                            CompactMetadataRowCard(
                                shape = shape,
                                icon = QingIcons.Location,
                                title = displayLocation
                                    ?: stringResource(R.string.exif_location_section),
                                subtitle = metadata.coordinatesFormatted,
                                subtitleTabular = true,
                                copyContentDescription = stringResource(R.string.exif_copy_info),
                                onCopyClick = { onCopyPath(metadata.coordinatesFormatted) },
                            )
                        }
                    }

                    item { shape ->
                        CompactMetadataRowCard(
                            shape = shape,
                            icon = QingIcons.Folder,
                            title = stringResource(R.string.exif_path_section),
                            subtitle = metadata.storagePathText,
                            subtitleMaxLines = 2,
                            copyContentDescription = stringResource(R.string.exif_copy_path),
                            onCopyClick = { onCopyPath(metadata.storagePathText) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderToneBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = QingShapeTokens.Pill,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.emphasized(),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CameraSpecsSegmentedCard(
    shape: RoundedCornerShape,
    cameraName: String,
    cameraSpecs: List<String>,
) {
    SettingsSegmentedCard(shape = shape) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = QingIcons.Camera,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = cameraName,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (cameraSpecs.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    cameraSpecs.forEach { spec ->
                        Surface(
                            shape = QingShapeTokens.ThumbnailChip,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Text(
                                text = spec,
                                style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMetadataRowCard(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    titleTabular: Boolean = false,
    subtitleTabular: Boolean = false,
    singleLineTitle: Boolean = false,
    subtitleMaxLines: Int = 1,
    copyContentDescription: String? = null,
    onCopyClick: (() -> Unit)? = null,
) {
    SettingsSegmentedCard(shape = shape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(32.dp),
                shape = CompactIconBadgeShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                val baseTitleStyle = MaterialTheme.typography.titleSmall.emphasized()
                Text(
                    text = title,
                    style = if (titleTabular) baseTitleStyle.tabularNumbers() else baseTitleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (singleLineTitle) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    val baseSubtitleStyle = MaterialTheme.typography.bodySmall
                    Text(
                        text = subtitle,
                        style = if (subtitleTabular) baseSubtitleStyle.tabularNumbers() else baseSubtitleStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (onCopyClick != null && copyContentDescription != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            pressedScale = 0.88f,
                            role = Role.Button,
                            onClick = onCopyClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = QingIcons.Copy,
                        contentDescription = copyContentDescription,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
