package io.github.wg2038.qinggallery.data.media

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/**
 * Pure scroll-throttling rules shared by UI scroll listeners and [MediaStoreThumbnailFetcher].
 */
object ScrollThrottleMath {
    const val FLING_DELAY_MILLIS = 85L
    const val FLING_VELOCITY_THRESHOLD_PX_PER_SEC = 900f

    fun isHighSpeedFlingVelocity(velocityY: Float): Boolean =
        abs(velocityY) >= FLING_VELOCITY_THRESHOLD_PX_PER_SEC

    fun computeDelayMillis(
        isScrollInProgress: Boolean,
        isFastScrubbing: Boolean,
        isFlinging: Boolean,
    ): Long = when {
        isFastScrubbing -> FLING_DELAY_MILLIS
        isScrollInProgress && isFlinging -> FLING_DELAY_MILLIS
        else -> 0L
    }
}

/**
 * Lock-free coordination bridge between grid fling / fast-scroller state and Coil thumbnail fetches.
 * Avoids extra allocations during 120Hz scroll frames and only debounces cache misses while flinging.
 */
class ScrollThrottleController {

    @Volatile
    private var isScrollInProgress: Boolean = false

    @Volatile
    private var isFastScrubbing: Boolean = false

    @Volatile
    private var isFlinging: Boolean = false

    fun updateScrollActive(active: Boolean) {
        isScrollInProgress = active
        if (!active) {
            isFlinging = false
        }
    }

    fun updateFastScrubbing(scrubbing: Boolean) {
        isFastScrubbing = scrubbing
    }

    fun onPreFling(velocityY: Float) {
        if (ScrollThrottleMath.isHighSpeedFlingVelocity(velocityY)) {
            isFlinging = true
        }
    }

    fun currentDelayMillis(): Long = ScrollThrottleMath.computeDelayMillis(
        isScrollInProgress = isScrollInProgress,
        isFastScrubbing = isFastScrubbing,
        isFlinging = isFlinging,
    )

    fun isScrolling(): Boolean = isScrollInProgress || isFastScrubbing
}

val LocalScrollThrottleController = staticCompositionLocalOf<ScrollThrottleController?> { null }

@Composable
fun BindGridScrollThrottle(
    gridState: LazyGridState,
    controller: ScrollThrottleController?,
) {
    LaunchedEffect(gridState, controller) {
        if (controller == null) return@LaunchedEffect
        bindScrollStateToThrottle(
            isScrollInProgress = { gridState.isScrollInProgress },
            controller = controller,
        )
    }
}

internal suspend fun bindScrollStateToThrottle(
    isScrollInProgress: () -> Boolean,
    controller: ScrollThrottleController,
) {
    try {
        snapshotFlow(isScrollInProgress)
            .distinctUntilChanged()
            .collect { active ->
                controller.updateScrollActive(active)
            }
    } finally {
        controller.updateScrollActive(false)
    }
}
