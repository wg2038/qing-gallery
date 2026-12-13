package io.github.wg2038.qinggallery.data.media

import android.os.SystemClock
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

    /**
     * Stagger applied to thumbnail cache misses right after a route settles, so the first grid of a
     * freshly pushed page does not decode its visible tiles in one burst on top of the transition.
     */
    const val ROUTE_ENTRY_DELAY_MILLIS = 96L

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

    @Volatile
    private var entryHoldUntilElapsedMs: Long = 0L

    fun updateScrollActive(active: Boolean) {
        isScrollInProgress = active
        if (!active) {
            isFlinging = false
        }
    }

    fun updateFastScrubbing(scrubbing: Boolean) {
        isFastScrubbing = scrubbing
    }

    /**
     * Briefly staggers thumbnail cache misses while a freshly opened page draws its first frames,
     * then lets them through normally. Lock-free and self-expiring, so a missed reset cannot stall
     * image loading.
     */
    fun holdThumbnailBurst(durationMillis: Long = ScrollThrottleMath.ROUTE_ENTRY_DELAY_MILLIS) {
        val now = SystemClock.elapsedRealtime()
        val until = now + durationMillis
        if (until > entryHoldUntilElapsedMs) {
            entryHoldUntilElapsedMs = until
        }
    }

    fun onPreFling(velocityY: Float) {
        if (ScrollThrottleMath.isHighSpeedFlingVelocity(velocityY)) {
            isFlinging = true
        }
    }

    fun currentDelayMillis(): Long {
        val scrollDelay = ScrollThrottleMath.computeDelayMillis(
            isScrollInProgress = isScrollInProgress,
            isFastScrubbing = isFastScrubbing,
            isFlinging = isFlinging,
        )
        if (scrollDelay > 0L) return scrollDelay
        return if (SystemClock.elapsedRealtime() < entryHoldUntilElapsedMs) {
            ScrollThrottleMath.ROUTE_ENTRY_DELAY_MILLIS
        } else {
            0L
        }
    }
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
