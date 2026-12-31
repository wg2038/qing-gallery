@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.moments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.media.COMPACT_THUMBNAIL_TARGET_PX
import io.github.wg2038.qinggallery.data.media.MOMENTS_STORY_TARGET_PX
import io.github.wg2038.qinggallery.data.media.ThumbnailCacheTier
import io.github.wg2038.qinggallery.data.media.buildMediaGridThumbnailRequest
import io.github.wg2038.qinggallery.data.media.buildMomentStoryThumbnailRequest
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule
import io.github.wg2038.qinggallery.ui.shell.LocalQingNavigationBottomInset
import io.github.wg2038.qinggallery.ui.viewer.registerViewerThumbnailBounds
import kotlin.math.absoluteValue

@Composable
fun MomentsScreen(
    state: MomentsUiState,
    onOpenStory: (MemoryStory) -> Unit,
    onOpenYearCapsule: (YearCapsule) -> Unit,
    onOpenRediscoverMedia: (Long, List<Long>) -> Unit,
    modifier: Modifier = Modifier,
    onScreenResumed: () -> Unit = {},
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnScreenResumed by rememberUpdatedState(onScreenResumed)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                latestOnScreenResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (state.isLoading) {
        MomentsLoadingPlaceholder(modifier = modifier)
        return
    }
    val hasContent = state.stories.isNotEmpty() ||
        state.rediscover.isNotEmpty() ||
        state.yearCapsules.isNotEmpty()
    if (!hasContent) {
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
        if (state.stories.isNotEmpty()) {
            item(key = "stories") {
                StoryPagerSection(
                    stories = state.stories,
                    onOpenStory = onOpenStory,
                )
            }
        }

        if (state.rediscover.isNotEmpty()) {
            item(key = "rediscover") {
                RediscoverSection(
                    items = state.rediscover,
                    onOpenRediscoverMedia = onOpenRediscoverMedia,
                )
            }
        }

        if (state.yearCapsules.isNotEmpty()) {
            item(key = "years") {
                YearCapsulesSection(
                    capsules = state.yearCapsules,
                    onOpenYearCapsule = onOpenYearCapsule,
                )
            }
        }
    }
}

@Composable
private fun MomentsLoadingPlaceholder(modifier: Modifier = Modifier) {
    val cardColor = MaterialTheme.colorScheme.surfaceContainerHigh
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .clip(QingShapeTokens.HeroMemoryCard)
                .background(cardColor),
        )
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .width(132.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(cardColor),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(cardColor),
                    )
                }
            }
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
private fun StoryPagerSection(
    stories: List<MemoryStory>,
    onOpenStory: (MemoryStory) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { stories.size })
    Column {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            key = { page -> stories.getOrNull(page)?.id ?: page },
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp),
        ) { page ->
            val story = stories.getOrNull(page) ?: return@HorizontalPager
            StoryCard(
                story = story,
                onClick = { onOpenStory(story) },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val pageOffset = ((pagerState.currentPage - page) +
                            pagerState.currentPageOffsetFraction)
                            .absoluteValue
                            .coerceIn(0f, 1f)
                        val scale = lerp(1f, 0.96f, pageOffset)
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
        if (stories.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                stories.indices.forEach { index ->
                    val selected = pagerState.currentPage == index
                    val width by animateDpAsState(
                        targetValue = if (selected) 24.dp else 6.dp,
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        label = "moments_pager_indicator_width",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .width(width)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                },
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryCard(
    story: MemoryStory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val locale = LocalLocale.current.platformLocale
    val title = memoryStoryTitle(resources, locale, story)
    val subtitle = memoryStorySubtitle(resources, locale, story)
    Surface(
        modifier = modifier
            .registerViewerThumbnailBounds(story.cover.id, cornerRadiusDp = 28f)
            .clip(QingShapeTokens.HeroMemoryCard)
            .qingSpringPress(pressedScale = 0.97f, role = Role.Button, onClick = onClick),
        shape = QingShapeTokens.HeroMemoryCard,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                MomentThumbnail(
                    media = story.cover,
                    contentDescription = null,
                    targetPx = MOMENTS_STORY_TARGET_PX,
                    cacheTier = ThumbnailCacheTier.MOMENTS_STORY,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    shape = QingShapeTokens.Pill,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.album_items_count,
                            story.count,
                            story.count,
                        ),
                        style = MaterialTheme.typography.labelSmall.emphasized().tabularNumbers(),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall.emphasized().tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.ArrowShape,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RediscoverSection(
    items: List<MediaItem>,
    onOpenRediscoverMedia: (Long, List<Long>) -> Unit,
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
        val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val slideSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
        AnimatedContent(
            targetState = items,
            contentKey = { list -> list.map { it.id } },
            transitionSpec = {
                (
                    fadeIn(effectsSpec) +
                        scaleIn(initialScale = 0.94f, animationSpec = spatialSpec) +
                        slideInHorizontally(animationSpec = slideSpec) { it / 18 }
                    ) togetherWith (
                    fadeOut(effectsSpec) +
                        scaleOut(targetScale = 0.94f, animationSpec = spatialSpec) +
                        slideOutHorizontally(animationSpec = slideSpec) { -it / 18 }
                    )
            },
            label = "moments_rediscover",
        ) { current ->
            val scopeIds = current.map { it.id }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                current.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowItems.forEach { media ->
                            MomentTile(
                                media = media,
                                onClick = { onOpenRediscoverMedia(media.id, scopeIds) },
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
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .qingSpringPress(pressedScale = 0.97f, role = Role.Button, onClick = onClick),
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
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.88f),
                contentColor = MaterialTheme.colorScheme.onSurface,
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
private fun YearCapsulesSection(
    capsules: List<YearCapsule>,
    onOpenYearCapsule: (YearCapsule) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.moments_year_capsules_title),
            style = MaterialTheme.typography.titleLarge.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val resources = LocalResources.current
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            capsules.forEachIndexed { index, capsule ->
                YearCapsuleRow(
                    capsule = capsule,
                    shape = yearCapsuleShape(index, capsules.size),
                    yearLabel = yearCapsuleTitle(resources, capsule.year),
                    onClick = { onOpenYearCapsule(capsule) },
                )
            }
        }
    }
}

private fun yearCapsuleShape(index: Int, total: Int): RoundedCornerShape = when {
    total == 1 -> RoundedCornerShape(24.dp)
    index == 0 -> RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = 8.dp,
        bottomEnd = 8.dp,
    )
    index == total - 1 -> RoundedCornerShape(
        topStart = 8.dp,
        topEnd = 8.dp,
        bottomStart = 24.dp,
        bottomEnd = 24.dp,
    )
    else -> RoundedCornerShape(8.dp)
}

@Composable
private fun YearCapsuleRow(
    capsule: YearCapsule,
    shape: RoundedCornerShape,
    yearLabel: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(shape)
            .qingSpringPress(pressedScale = 0.98f, role = Role.Button, onClick = onClick),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = yearLabel,
                    style = MaterialTheme.typography.headlineSmall.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.album_items_count,
                        capsule.count,
                        capsule.count,
                    ),
                    style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            YearCapsulePreview(capsule = capsule)
        }
    }
}

@Composable
private fun YearCapsulePreview(capsule: YearCapsule) {
    val second = capsule.items.firstOrNull { it.id != capsule.cover.id }
    if (second == null) {
        MomentThumbnail(
            media = capsule.cover,
            contentDescription = null,
            targetPx = COMPACT_THUMBNAIL_TARGET_PX,
            modifier = Modifier
                .width(88.dp)
                .height(60.dp)
                .registerViewerThumbnailBounds(capsule.cover.id, cornerRadiusDp = 14f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
    } else {
        Box(
            modifier = Modifier
                .width(118.dp)
                .height(60.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(62.dp)
                    .height(52.dp)
                    .registerViewerThumbnailBounds(second.id, cornerRadiusDp = 14f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                MomentThumbnail(
                    media = second,
                    contentDescription = null,
                    targetPx = COMPACT_THUMBNAIL_TARGET_PX,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(66.dp)
                    .height(56.dp)
                    .registerViewerThumbnailBounds(capsule.cover.id, cornerRadiusDp = 14f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                MomentThumbnail(
                    media = capsule.cover,
                    contentDescription = null,
                    targetPx = COMPACT_THUMBNAIL_TARGET_PX,
                    modifier = Modifier.fillMaxSize(),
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
    cacheTier: ThumbnailCacheTier = ThumbnailCacheTier.DEFAULT,
) {
    val context = LocalContext.current
    val request = remember(media.id, media.dateModifiedSeconds, media.contentUri, targetPx, cacheTier) {
        if (cacheTier == ThumbnailCacheTier.MOMENTS_STORY) {
            buildMomentStoryThumbnailRequest(context, media, targetPx)
        } else {
            buildMediaGridThumbnailRequest(context, media, targetPx)
        }
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
