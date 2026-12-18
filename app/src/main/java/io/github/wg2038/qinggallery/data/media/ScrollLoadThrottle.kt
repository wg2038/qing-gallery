package io.github.wg2038.qinggallery.data.media

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshotFlow
import java.util.concurrent.ConcurrentHashMap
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

    private val activeScrollTokens = ConcurrentHashMap.newKeySet<Any>()
    private val activeFastScrubTokens = ConcurrentHashMap.newKeySet<Any>()

    @Volatile
    private var isFlinging: Boolean = false

    fun updateScrollActive(active: Boolean, token: Any = DEFAULT_SCROLL_TOKEN) {
        if (active) {
            activeScrollTokens.add(token)
        } else {
            activeScrollTokens.remove(token)
            if (activeScrollTokens.isEmpty()) {
                isFlinging = false
            }
        }
    }

    fun updateFastScrubbing(scrubbing: Boolean, token: Any = DEFAULT_SCRUB_TOKEN) {
        if (scrubbing) {
            activeFastScrubTokens.add(token)
        } else {
            activeFastScrubTokens.remove(token)
        }
    }

    fun releaseScope(token: Any) {
        activeScrollTokens.remove(token)
        activeFastScrubTokens.remove(token)
        if (activeScrollTokens.isEmpty()) {
            isFlinging = false
        }
    }

    fun onPreFling(velocityY: Float) {
        if (ScrollThrottleMath.isHighSpeedFlingVelocity(velocityY)) {
            isFlinging = true
        }
    }

    fun currentDelayMillis(): Long = ScrollThrottleMath.computeDelayMillis(
        isScrollInProgress = activeScrollTokens.isNotEmpty(),
        isFastScrubbing = activeFastScrubTokens.isNotEmpty(),
        isFlinging = isFlinging,
    )

    fun isScrolling(): Boolean = activeScrollTokens.isNotEmpty() || activeFastScrubTokens.isNotEmpty()

    companion object {
        private val DEFAULT_SCROLL_TOKEN = Any()
        private val DEFAULT_SCRUB_TOKEN = Any()
    }
}

val LocalScrollThrottleController = staticCompositionLocalOf<ScrollThrottleController?> { null }

@Composable
fun BindGridScrollThrottle(
    gridState: LazyGridState,
    controller: ScrollThrottleController?,
    token: Any = gridState,
) {
    LaunchedEffect(gridState, controller, token) {
        if (controller == null) return@LaunchedEffect
        bindScrollStateToThrottle(
            isScrollInProgress = { gridState.isScrollInProgress },
            controller = controller,
            token = token,
        )
    }
}

internal suspend fun bindScrollStateToThrottle(
    isScrollInProgress: () -> Boolean,
    controller: ScrollThrottleController,
    token: Any = Any(),
) {
    try {
        snapshotFlow(isScrollInProgress)
            .distinctUntilChanged()
            .collect { active ->
                controller.updateScrollActive(active, token)
            }
    } finally {
        controller.releaseScope(token)
    }
}
