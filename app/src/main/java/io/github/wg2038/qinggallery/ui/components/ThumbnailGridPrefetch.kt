package io.github.wg2038.qinggallery.ui.components

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import io.github.wg2038.qinggallery.data.media.ThumbnailRequestPriority
import io.github.wg2038.qinggallery.data.media.buildMediaGridThumbnailRequest
import io.github.wg2038.qinggallery.domain.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private const val PREFETCH_SETTLE_DELAY_MS = 60L
private const val PREFETCH_MIN_ITEMS = 24
private const val PREFETCH_MAX_ITEMS = 48
private const val PREFETCH_PARALLEL_LANES = 2

private data class VisibleWindow(
    val firstIndex: Int,
    val lastIndex: Int,
    val visibleCount: Int,
)

/**
 * Keeps roughly two screens ahead of the viewport warm using the same requests as visible grid
 * tiles. New scroll windows cancel the previous batch immediately; high-speed flings emit new
 * windows every frame so the 60ms debounce naturally waits until scrolling settles, while slow
 * drags can still fill the next rows ahead of time. Prefetch requests use their own bounded decode
 * lane so visible tiles always keep their full concurrency.
 */
@Composable
fun ThumbnailGridPrefetchEffect(
    gridState: LazyGridState,
    targetPx: Int,
    resetKey: Any?,
    itemAt: (Int) -> MediaItem?,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY,
                -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val latestItemAt by rememberUpdatedState(itemAt)
    val latestTargetPx by rememberUpdatedState(targetPx)

    LaunchedEffect(gridState, resetKey, targetPx, isResumed) {
        if (!isResumed) return@LaunchedEffect
        var previousFirstIndex: Int? = null
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) {
                null
            } else {
                VisibleWindow(
                    firstIndex = visible.first().index,
                    lastIndex = visible.maxOf { it.index },
                    visibleCount = visible.size,
                )
            }
        }
            .distinctUntilChanged()
            .collectLatest { window ->
                if (window == null) return@collectLatest
                val scrollUp = previousFirstIndex?.let { window.firstIndex < it } == true
                previousFirstIndex = window.firstIndex
                delay(PREFETCH_SETTLE_DELAY_MS)

                val loader = SingletonImageLoader.get(context)
                val totalItems = gridState.layoutInfo.totalItemsCount
                val prefetchCount = (window.visibleCount * 2)
                    .coerceIn(PREFETCH_MIN_ITEMS, PREFETCH_MAX_ITEMS)
                val requests = ArrayList<coil3.request.ImageRequest>(prefetchCount)
                if (scrollUp) {
                    var index = window.firstIndex - 1
                    var scanned = 0
                    while (index >= 0 && requests.size < prefetchCount && scanned < prefetchCount * 2) {
                        latestItemAt(index)?.let { media ->
                            requests += buildMediaGridThumbnailRequest(
                                context = context,
                                media = media,
                                targetPx = latestTargetPx,
                                priority = ThumbnailRequestPriority.PREFETCH,
                            )
                        }
                        index--
                        scanned++
                    }
                } else {
                    var index = window.lastIndex + 1
                    var scanned = 0
                    while (
                        index < totalItems &&
                        requests.size < prefetchCount &&
                        scanned < prefetchCount * 2
                    ) {
                        latestItemAt(index)?.let { media ->
                            requests += buildMediaGridThumbnailRequest(
                                context = context,
                                media = media,
                                targetPx = latestTargetPx,
                                priority = ThumbnailRequestPriority.PREFETCH,
                            )
                        }
                        index++
                        scanned++
                    }
                }
                val semaphore = Semaphore(PREFETCH_PARALLEL_LANES)
                coroutineScope {
                    requests.forEach { request ->
                        launch {
                            semaphore.withPermit {
                                try {
                                    loader.execute(request)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (_: Throwable) {
                                    // Prefetch is best effort; visible requests retry on demand.
                                }
                            }
                        }
                    }
                }
            }
    }
}
