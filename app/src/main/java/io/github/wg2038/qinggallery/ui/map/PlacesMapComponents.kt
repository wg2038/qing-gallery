package io.github.wg2038.qinggallery.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.MediaThumbnailModel
import io.github.wg2038.qinggallery.data.media.PLACES_COVER_TARGET_PX
import io.github.wg2038.qinggallery.data.media.mediaThumbnailCacheKey
import io.github.wg2038.qinggallery.data.media.mediaThumbnailDiskCacheKey
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup

/**
 * Pure offline M3E card list grouping geotagged media by city/place without dividers or chevrons.
 */
@Composable
fun CityPlacesListView(
    groups: List<CityPlaceGroup>,
    onGroupClick: (CityPlaceGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = navBottomPadding + 24.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items = groups, key = { it.id }) { group ->
            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(QingShapeTokens.AlbumCard)
                    .qingSpringPress(onClick = { onGroupClick(group) }),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(QingShapeTokens.ThumbnailChip)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        val coverItem = group.coverItem
                        val cacheKey = mediaThumbnailCacheKey(
                            mediaId = coverItem.id,
                            dateModifiedSeconds = coverItem.dateModifiedSeconds,
                            targetPx = PLACES_COVER_TARGET_PX,
                            mediaType = coverItem.mediaType,
                        )
                        val request = remember(cacheKey, coverItem.contentUri) {
                            ImageRequest.Builder(context)
                                .data(
                                    MediaThumbnailModel(
                                        mediaId = coverItem.id,
                                        contentUri = coverItem.contentUri,
                                        mediaType = coverItem.mediaType,
                                        dateModifiedSeconds = coverItem.dateModifiedSeconds,
                                        targetPx = PLACES_COVER_TARGET_PX,
                                        width = coverItem.width,
                                        height = coverItem.height,
                                    ),
                                )
                                .size(PLACES_COVER_TARGET_PX, PLACES_COVER_TARGET_PX)
                                .precision(Precision.INEXACT)
                                .memoryCacheKey(cacheKey)
                                .diskCacheKey(
                                    mediaThumbnailDiskCacheKey(
                                        mediaId = coverItem.id,
                                        dateModifiedSeconds = coverItem.dateModifiedSeconds,
                                        mediaType = coverItem.mediaType,
                                    ),
                                )
                                .crossfade(false)
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = group.cityName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = group.cityName,
                            style = MaterialTheme.typography.titleMedium.emphasized(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!group.subtitle.isNullOrBlank()) {
                            Text(
                                text = group.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = pluralStringResource(R.plurals.album_items_count, group.items.size, group.items.size),
                            style = MaterialTheme.typography.labelMedium.emphasized().tabularNumbers(),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
