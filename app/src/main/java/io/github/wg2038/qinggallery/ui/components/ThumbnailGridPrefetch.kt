package io.github.wg2038.qinggallery.ui.components

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import io.github.wg2038.qinggallery.data.media.ThumbnailRequestPriority
import io.github.wg2038.qinggallery.data.media.buildMediaGridThumbnailRequest
import io.github.wg2038.qinggallery.domain.model.MediaItem
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private const val PREFETCH_SETTLE_DELAY_MS = 140L
private const val PREFETCH_MAX_ITEMS = 24
private const val PREFETCH_PARALLEL_LANES = 2

/**
 * After scrolling settles, warms the next off-screen rows one thumbnail at a time using the same
 * requests as the visible grid tiles. Work is cancelled immediately when scrolling resumes, so it
 * never competes with the visible viewport or changes scroll feel.
 */
@Composable
fun ThumbnailGridPrefetchEffect(
    gridState: LazyGridState,
    targetPx: Int,
    resetKey: Any?,
    itemAt: (Int) -> MediaItem?,
) {
    val context = LocalContext.current
    val latestItemAt by rememberUpdatedState(itemAt)
    val latestTargetPx by rememberUpdatedState(targetPx)

    LaunchedEffect(gridState, resetKey) {
        snapshotFlow {
            if (gridState.isScrollInProgress) {
                null
            } else {
                gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index }
            }
        }
            .distinctUntilChanged()
            .collectLatest { lastVisible ->
                if (lastVisible == null) return@collectLatest
                delay(PREFETCH_SETTLE_DELAY_MS)
                if (gridState.isScrollInProgress) return@collectLatest

                val loader = SingletonImageLoader.get(context)
                val totalItems = gridState.layoutInfo.totalItemsCount
                val requests = ArrayList<coil3.request.ImageRequest>(PREFETCH_MAX_ITEMS)
                var index = lastVisible + 1
                while (index < totalItems && requests.size < PREFETCH_MAX_ITEMS) {
                    val media = latestItemAt(index)
                    if (media != null) {
                        requests += buildMediaGridThumbnailRequest(
                            context = context,
                            media = media,
                            targetPx = latestTargetPx,
                            priority = ThumbnailRequestPriority.PREFETCH,
                        )
                    }
                    index++
                }
                requests.chunked(PREFETCH_PARALLEL_LANES).forEach { lane ->
                    if (gridState.isScrollInProgress) return@collectLatest
                    coroutineScope {
                        lane.forEach { request ->
                            launch {
                                if (!gridState.isScrollInProgress) {
                                    runCatching { loader.execute(request) }
                                }
                            }
                        }
                    }
                }
            }
    }
}
