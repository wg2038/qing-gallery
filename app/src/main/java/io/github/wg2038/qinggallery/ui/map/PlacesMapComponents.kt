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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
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
                        val request = remember(group.coverItem.contentUri) {
                            ImageRequest.Builder(context)
                                .data(group.coverItem.contentUri)
                                .precision(Precision.INEXACT)
                                .crossfade(true)
                                .size(240)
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

/**
 * Centered M3E grant view shown before media location permission is granted: an expressive
 * location emblem, a single title, and one capsule primary action. No explanatory paragraph:
 * without the permission there is nothing geotagged to summarise or scan yet.
 */
@Composable
fun MediaLocationPermissionGrantView(
    onGrantClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier.padding(32.dp),
    ) {
        Surface(
            shape = QingShapeTokens.HeroMemoryCard,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(
                imageVector = QingIcons.Location,
                contentDescription = null,
                modifier = Modifier
                    .padding(24.dp)
                    .size(48.dp),
            )
        }
        Text(
            text = stringResource(R.string.map_location_perm_title),
            style = MaterialTheme.typography.titleLarge.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Button(
            onClick = onGrantClick,
            shape = QingShapeTokens.Pill,
            modifier = Modifier.padding(top = 4.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 36.dp,
                vertical = 14.dp,
            ),
        ) {
            Text(
                text = stringResource(R.string.map_location_perm_cta),
                style = MaterialTheme.typography.labelLarge.emphasized(),
            )
        }
    }
}
