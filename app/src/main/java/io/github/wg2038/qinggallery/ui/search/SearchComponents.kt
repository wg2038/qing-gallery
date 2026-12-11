package io.github.wg2038.qinggallery.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.usecase.LocationCluster

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchDiscoveryContent(
    state: SearchUiState,
    onLocationClick: (String) -> Unit,
    onOpenPlacesMap: () -> Unit,
    onCategoryClick: (QuickCollectionType) -> Unit,
    onPresetQueryClick: (String) -> Unit,
    onFolderClick: (AlbumBucket) -> Unit,
) {
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        contentPadding = PaddingValues(top = 12.dp, bottom = navBottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "places_section") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.search_places_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.TextButton(onClick = onOpenPlacesMap) {
                        Icon(
                            imageVector = QingIcons.Location,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.search_open_places_map))
                    }
                }

                if (state.locations.isEmpty()) {
                    Surface(
                        shape = QingShapeTokens.AlbumCard,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clickable(onClick = onOpenPlacesMap),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = QingIcons.Location,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.search_places_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(state.locations, key = { it.label }) { place ->
                            PlaceClusterCard(place = place, onClick = { onLocationClick(place.label) })
                        }
                    }
                }
            }
        }

        item(key = "categories_section") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.search_categories_title),
                    style = MaterialTheme.typography.titleMedium.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.categorySummaries.forEach { summary ->
                        CategoryPill(summary = summary, onClick = { onCategoryClick(summary.type) })
                    }
                }
            }
        }

        if (state.quickDateChips.isNotEmpty()) {
            item(key = "dates_section") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.search_dates_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.quickDateChips.forEach { chip ->
                            SuggestionPill(label = chip, onClick = { onPresetQueryClick(chip) })
                        }
                    }
                }
            }
        }

        if (state.folderChips.isNotEmpty()) {
            item(key = "folders_section") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.search_albums_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.folderChips.forEach { album ->
                            SuggestionPill(
                                label = "${album.bucketName} · ${album.itemCount}",
                                onClick = { onFolderClick(album) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceClusterCard(
    place: LocationCluster,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier
            .width(124.dp)
            .height(144.dp)
            .clip(QingShapeTokens.AlbumCard)
            .clickable(onClick = onClick),
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = remember(place.coverUri) {
                    ImageRequest.Builder(context)
                        .data(place.coverUri)
                        .size(320)
                        .crossfade(false)
                        .build()
                },
                contentDescription = place.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.4f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.78f),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
            ) {
                Text(
                    text = place.label,
                    style = MaterialTheme.typography.labelLarge.emphasized(),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = place.count.toString(),
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = Color.White.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun CategoryPill(
    summary: QuickCollectionSummary,
    onClick: () -> Unit,
) {
    val (labelRes, icon) = when (summary.type) {
        QuickCollectionType.SCREENSHOTS -> R.string.collection_screenshots to QingIcons.Screenshot
        QuickCollectionType.VIDEOS -> R.string.collection_videos to QingIcons.VideoCam
        QuickCollectionType.GIFS -> R.string.collection_gifs to QingIcons.Gif
        QuickCollectionType.FAVORITES -> R.string.collection_favorites to QingIcons.Favorite
        QuickCollectionType.TRASH -> R.string.collection_trash to QingIcons.Delete
        QuickCollectionType.DOWNLOADS -> R.string.collection_downloads to QingIcons.Download
    }
    Surface(
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier
            .clip(QingShapeTokens.Pill)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                text = "${stringResource(labelRes)} (${summary.count})",
                style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
            )
        }
    }
}

@Composable
private fun SuggestionPill(
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = QingShapeTokens.Pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(QingShapeTokens.Pill)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}
