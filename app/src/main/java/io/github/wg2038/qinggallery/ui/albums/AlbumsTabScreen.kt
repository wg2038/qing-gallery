package io.github.wg2038.qinggallery.ui.albums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.data.media.BindGridScrollThrottle
import io.github.wg2038.qinggallery.data.media.LocalScrollThrottleController
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.collections.AlbumBucketCard
import io.github.wg2038.qinggallery.ui.collections.CollectionsIntent
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.collections.HiddenFoldersSheet
import io.github.wg2038.qinggallery.ui.components.BentoHeroTileCard
import io.github.wg2038.qinggallery.ui.components.BentoTileSpec
import io.github.wg2038.qinggallery.ui.components.quickCountOf

/**
 * Primary Albums tab (Tab 2) presenting Favorites & Videos quick collections
 * and device folders with pin/hide controls.
 */
@Composable
fun AlbumsTabScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenAlbumBucket: (AlbumBucket) -> Unit,
    modifier: Modifier = Modifier,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val throttleController = LocalScrollThrottleController.current
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BindGridScrollThrottle(gridState = gridState, controller = throttleController)

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = navBottomPadding + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(
            key = "quick_system_albums",
            span = { GridItemSpan(2) },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoHeroTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_favorites),
                        count = quickCountOf(state.quickCards, QuickCollectionType.FAVORITES),
                        icon = QingIcons.Favorite,
                        badgeShape = QingExpressiveShapes.sunnyBadge(),
                        badgeContainerColor = MaterialTheme.colorScheme.primary,
                        badgeContentColor = MaterialTheme.colorScheme.onPrimary,
                        cardContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        cardContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = { onOpenQuickCollection(QuickCollectionType.FAVORITES) },
                    ),
                    modifier = Modifier.weight(1f),
                )
                BentoHeroTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_videos),
                        count = quickCountOf(state.quickCards, QuickCollectionType.VIDEOS),
                        icon = QingIcons.VideoCam,
                        badgeShape = QingExpressiveShapes.cloverEmblem(),
                        badgeContainerColor = MaterialTheme.colorScheme.secondary,
                        badgeContentColor = MaterialTheme.colorScheme.onSecondary,
                        cardContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        cardContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = { onOpenQuickCollection(QuickCollectionType.VIDEOS) },
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(
            key = "device_folders_header",
            span = { GridItemSpan(2) },
        ) {
            DeviceFoldersSectionHeader(
                hiddenCount = state.hiddenAlbums.size,
                onOpenHiddenClick = { viewModel.onIntent(CollectionsIntent.OpenHiddenSheet) },
            )
        }

        items(
            items = state.visibleAlbums,
            key = { album -> "bucket_${album.bucketId}" },
        ) { album ->
            AlbumBucketCard(
                album = album,
                onClick = { onOpenAlbumBucket(album) },
                onTogglePin = {
                    viewModel.onIntent(
                        CollectionsIntent.TogglePinBucket(album.bucketId, album.isPinned),
                    )
                },
                onToggleHide = {
                    viewModel.onIntent(
                        CollectionsIntent.ToggleHideBucket(album.bucketId, album.isHidden),
                    )
                },
            )
        }
    }

    if (state.showHiddenSheet) {
        HiddenFoldersSheet(
            hiddenAlbums = state.hiddenAlbums,
            onUnhide = { bucketId ->
                viewModel.onIntent(CollectionsIntent.ToggleHideBucket(bucketId, currentlyHidden = true))
            },
            onDismiss = { viewModel.onIntent(CollectionsIntent.CloseHiddenSheet) },
        )
    }
}
