package io.github.wg2038.qinggallery.ui.moments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.COMPACT_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.GRID_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.buildMediaGridThumbnailRequest
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup
import io.github.wg2038.qinggallery.ui.viewer.registerViewerThumbnailBounds
import io.github.wg2038.qinggallery.ui.shell.LocalQingNavigationBottomInset
import java.time.Instant
import java.time.ZoneId

@Composable
fun MomentsScreen(
    state: MomentsUiState,
    onOpenMediaViewer: (Long) -> Unit,
    onOpenPlace: (CityPlaceGroup) -> Unit,
    onOpenPlacesMap: () -> Unit,
    modifier: Modifier = Modifier,
    onScreenResumed: () -> Unit = {},
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) { onScreenResumed() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onScreenResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            QingMorphingIndicator(modifier = Modifier.size(44.dp))
        }
        return
    }
    if (state.hero == null && state.places.isEmpty()) {
        MomentsEmptyState(modifier = modifier)
        return
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val shellBottomInset = LocalQingNavigationBottomInset.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = 4.dp,
            bottom = navBottomPadding + shellBottomInset + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        state.hero?.let { hero ->
            item(key = "hero") {
                MemoryHeroCard(
                    hero = hero,
                    onOpenMediaViewer = onOpenMediaViewer,
                )
            }
        }

        if (state.rediscover.isNotEmpty()) {
            item(key = "rediscover") {
                RediscoverSection(
                    items = state.rediscover,
                    onOpenMediaViewer = onOpenMediaViewer,
                )
            }
        }

        item(key = "places") {
            PlacesSection(
                places = state.places,
                onOpenPlace = onOpenPlace,
                onOpenPlacesMap = onOpenPlacesMap,
            )
        }
    }
}

@Composable
private fun MomentsEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = QingIcons.Moments,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.moments_empty_title),
            style = MaterialTheme.typography.titleLarge.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.moments_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MemoryHeroCard(
    hero: MomentsHero,
    onOpenMediaViewer: (Long) -> Unit,
) {
    val items = hero.items
    if (items.isEmpty()) return
    val years = remember(items) {
        val zone = ZoneId.systemDefault()
        items.map { Instant.ofEpochMilli(it.effectiveDateMillis).atZone(zone).year }
            .distinct()
            .sortedDescending()
            .joinToString(" · ")
    }
    val countText = pluralStringResource(R.plurals.album_items_count, items.size, items.size)
    val subtitle = listOf(years, countText).filter { it.isNotBlank() }.joinToString(" · ")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(286.dp)
            .registerViewerThumbnailBounds(items.first().id, cornerRadiusDp = 28f)
            .clip(QingShapeTokens.HeroMemoryCard)
            .clickable { onOpenMediaViewer(items.first().id) },
        shape = QingShapeTokens.HeroMemoryCard,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            MomentThumbnail(
                media = items.first(),
                contentDescription = null,
                targetPx = GRID_THUMBNAIL_TARGET_PX,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.42f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
            )
            if (items.size > 1) {
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = Color.Black.copy(alpha = 0.52f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "+${items.size - 1}",
                        style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(
                        if (hero.kind == MomentsHeroKind.ON_THIS_DAY) {
                            R.string.moments_on_this_day
                        } else {
                            R.string.moments_recent
                        },
                    ),
                    style = MaterialTheme.typography.headlineMedium.emphasized(),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                    color = Color.White.copy(alpha = 0.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MomentCollage(
    items: List<MediaItem>,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    if (items.size >= 3) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1.35f)
                    .fillMaxHeight(),
            ) {
                MomentThumbnail(
                    media = items[0],
                    contentDescription = null,
                    targetPx = GRID_THUMBNAIL_TARGET_PX,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    MomentThumbnail(
                        media = items[1],
                        contentDescription = null,
                        targetPx = COMPACT_THUMBNAIL_TARGET_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    MomentThumbnail(
                        media = items[2],
                        contentDescription = null,
                        targetPx = COMPACT_THUMBNAIL_TARGET_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    } else if (items.size == 2) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items.take(2).forEach { media ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    MomentThumbnail(
                        media = media,
                        contentDescription = null,
                        targetPx = GRID_THUMBNAIL_TARGET_PX,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    } else {
        MomentThumbnail(
            media = items.first(),
            contentDescription = null,
            targetPx = GRID_THUMBNAIL_TARGET_PX,
            modifier = modifier,
        )
    }
}

@Composable
private fun RediscoverSection(
    items: List<MediaItem>,
    onOpenMediaViewer: (Long) -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.moments_rediscover_title),
            style = MaterialTheme.typography.titleLarge.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(
            targetState = items,
            transitionSpec = {
                fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec)
            },
            label = "moments_rediscover",
        ) { current ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                current.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        rowItems.forEach { media ->
                            MomentTile(
                                media = media,
                                onClick = { onOpenMediaViewer(media.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentTile(
    media: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .registerViewerThumbnailBounds(media.id, cornerRadiusDp = 18f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        MomentThumbnail(
            media = media,
            contentDescription = media.displayName,
            targetPx = COMPACT_THUMBNAIL_TARGET_PX,
            modifier = Modifier.fillMaxSize(),
        )
        if (media.mediaType == MediaType.VIDEO) {
            Surface(
                shape = QingShapeTokens.Pill,
                color = Color.Black.copy(alpha = 0.52f),
                contentColor = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
            ) {
                Icon(
                    imageVector = QingIcons.Play,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(3.dp)
                        .size(12.dp),
                )
            }
        }
    }
}

@Composable
private fun PlacesSection(
    places: List<CityPlaceGroup>,
    onOpenPlace: (CityPlaceGroup) -> Unit,
    onOpenPlacesMap: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.search_places_title),
                style = MaterialTheme.typography.titleLarge.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenPlacesMap) {
                Text(stringResource(R.string.search_open_places_map))
            }
        }
        if (places.isEmpty()) {
            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(QingShapeTokens.AlbumCard)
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
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val featured = places.first()
                FeaturedPlaceCard(
                    group = featured,
                    onClick = { onOpenPlace(featured) },
                )
                val rest = places.drop(1).take(4)
                rest.chunked(2).forEachIndexed { rowIndex, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEachIndexed { columnIndex, group ->
                            PlaceBentoCard(
                                group = group,
                                shape = placeCardShape(rowIndex * 2 + columnIndex),
                                onClick = { onOpenPlace(group) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private val FeaturedPlaceShape = RoundedCornerShape(
    topStart = 32.dp,
    topEnd = 32.dp,
    bottomStart = 16.dp,
    bottomEnd = 16.dp,
)

private fun placeCardShape(index: Int): RoundedCornerShape = when (index % 4) {
    0 -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
    1 -> RoundedCornerShape(topStart = 12.dp, topEnd = 28.dp, bottomStart = 12.dp, bottomEnd = 28.dp)
    2 -> RoundedCornerShape(topStart = 28.dp, topEnd = 12.dp, bottomStart = 28.dp, bottomEnd = 12.dp)
    else -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 28.dp, bottomEnd = 28.dp)
}

@Composable
private fun FeaturedPlaceCard(
    group: CityPlaceGroup,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(188.dp)
            .clip(FeaturedPlaceShape)
            .clickable(onClick = onClick),
        shape = FeaturedPlaceShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (group.items.size >= 3) {
                MomentCollage(
                    items = group.items.take(3),
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MomentThumbnail(
                    media = group.coverItem,
                    contentDescription = group.cityName,
                    targetPx = GRID_THUMBNAIL_TARGET_PX,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.3f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.82f),
                        ),
                    ),
            )
            Surface(
                shape = QingShapeTokens.Pill,
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = QingIcons.Location,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = pluralStringResource(
                            R.plurals.album_items_count,
                            group.items.size,
                            group.items.size,
                        ),
                        style = MaterialTheme.typography.labelSmall.emphasized().tabularNumbers(),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = group.cityName,
                    style = MaterialTheme.typography.headlineSmall.emphasized(),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!group.subtitle.isNullOrBlank()) {
                    Text(
                        text = group.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceBentoCard(
    group: CityPlaceGroup,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .height(144.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            MomentThumbnail(
                media = group.coverItem,
                contentDescription = group.cityName,
                targetPx = COMPACT_THUMBNAIL_TARGET_PX,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.4f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = group.cityName,
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.album_items_count,
                        group.items.size,
                        group.items.size,
                    ),
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = Color.White.copy(alpha = 0.82f),
                )
            }
        }
    }
}

@Composable
private fun MomentThumbnail(
    media: MediaItem,
    contentDescription: String?,
    targetPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val request = remember(media.id, media.dateModifiedSeconds, media.contentUri, targetPx) {
        buildMediaGridThumbnailRequest(context, media, targetPx)
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
