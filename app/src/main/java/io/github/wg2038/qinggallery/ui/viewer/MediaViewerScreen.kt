@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.wg2038.qinggallery.core.findHostActivity
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackDefaults
import io.github.wg2038.qinggallery.core.designsystem.theme.QingDarkOverlayTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.HeroBoundsMath
import io.github.wg2038.qinggallery.ui.components.PermanentDeleteConfirmDialog
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.ui.viewer.components.ActivePageHeroSource
import io.github.wg2038.qinggallery.ui.viewer.components.ExifInfoBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.HeroDismissTrigger
import io.github.wg2038.qinggallery.ui.viewer.components.HeroViewerTransitionState
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerBottomActionCapsule
import io.github.wg2038.qinggallery.ui.viewer.components.viewerBottomOverlayEnter
import io.github.wg2038.qinggallery.ui.viewer.components.viewerBottomOverlayExit
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerTopOverlayBar
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerTrashBottomCapsule
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperApplyResult
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperPreviewOverlay
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperSetter
import io.github.wg2038.qinggallery.ui.viewer.components.ZoomableMediaPage
import io.github.wg2038.qinggallery.ui.viewer.components.newGalleryExoPlayer
import io.github.wg2038.qinggallery.ui.viewer.components.toComposeRect
import io.github.wg2038.qinggallery.ui.viewer.components.toHeroRect
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private data class PendingViewerWrite(
    val action: ViewerWriteAction,
    val targetId: Long,
)

private val PendingViewerWriteSaver = Saver<MutableState<PendingViewerWrite?>, String>(
    save = { state ->
        state.value?.let { pending -> "${pending.action.name}|${pending.targetId}" }
    },
    restore = { saved ->
        val parts = saved.split('|')
        val action = ViewerWriteAction.entries.firstOrNull { it.name == parts.firstOrNull() }
        val targetId = parts.getOrNull(1)?.toLongOrNull()
        mutableStateOf(
            if (action != null && targetId != null) PendingViewerWrite(action, targetId) else null,
        )
    },
)

internal fun shouldResumeVideoAfterSystemWrite(
    action: ViewerWriteAction,
    targetId: Long,
    resumeTargetId: Long?,
    currentMediaId: String?,
    isClosing: Boolean,
    isCoveredByEditor: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
): Boolean =
    (action == ViewerWriteAction.FAVORITE || action == ViewerWriteAction.UNFAVORITE) &&
        resumeTargetId == targetId &&
        currentMediaId == targetId.toString() &&
        !isClosing &&
        !isCoveredByEditor &&
        !playWhenReady &&
        playbackState != Player.STATE_ENDED &&
        playbackState != Player.STATE_IDLE

/**
 * Immersive fullscreen media viewer hosted as a top-level transparent overlay with M3E
 * shared-bounds enter, real-time drag-to-dismiss reveal over the live underlying grid,
 * predictive back tracking, and spring Hero Return to the active page's visible slot.
 */
internal fun shouldHoistTrashUndoSnackbar(
    currentItemCount: Int,
    trashedItemCount: Int,
): Boolean = currentItemCount <= trashedItemCount

internal fun shouldDispatchSettledPageChanged(
    settledPage: Int,
    lastSettledPage: Int,
): Boolean = settledPage != lastSettledPage

internal fun isSettledPagePendingListShift(
    settledMediaId: Long?,
    stateCurrentMediaId: Long?,
): Boolean =
    stateCurrentMediaId != null && settledMediaId != stateCurrentMediaId

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaViewerScreen(
    viewModel: MediaViewerViewModel,
    onNavigateBack: () -> Unit,
    onEditMedia: (Long, MediaType) -> Unit,
    modifier: Modifier = Modifier,
    skipEnterAnimation: Boolean = false,
    // True while an editor is stacked above this viewer: playback pauses and back handling is
    // handed to the editor layer, so a predictive swipe shrinks the editor onto this surface
    // instead of driving the viewer's own hero-dismiss underneath it.
    isCoveredByEditor: Boolean = false,
    onClosingChanged: (Boolean) -> Unit = {},
    onDisplayedMediaChanged: (Long) -> Unit = {},
    onShowClosingTrashUndo: ((List<MediaItem>) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val density = LocalDensity.current
    val view = LocalView.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val boundsRegistry = LocalViewerBoundsRegistry.current

    // The slot the viewer expands from / flies back to. Held as state (not a one-shot read) because
    // the tapped tile can be placed on the very frame that opens the viewer; the enter effect
    // refreshes it once before the spring starts when the first read came back empty.
    var sourceRootRect by remember(state.initialMediaId) {
        mutableStateOf(boundsRegistry?.boundsFor(state.initialMediaId))
    }
    var sourceCornerRadii by remember(state.initialMediaId) {
        mutableStateOf(boundsRegistry?.cornerRadiiFor(state.initialMediaId) ?: ViewerCornerRadii.Zero)
    }
    var viewerOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val heroState = remember { HeroViewerTransitionState() }
    val activePageHeroSource = remember { ActivePageHeroSource() }

    var dragDismissProgress by remember { mutableFloatStateOf(0f) }
    var currentDisplayedMediaId by remember { mutableStateOf<Long?>(null) }
    var pendingWrite by rememberSaveable(saver = PendingViewerWriteSaver) {
        mutableStateOf<PendingViewerWrite?>(null)
    }
    var resumeVideoIdAfterFavoriteWrite by remember { mutableStateOf<Long?>(null) }
    var dismissDragResumeVideoId by remember { mutableStateOf<Long?>(null) }
    var isApplyingWallpaper by remember { mutableStateOf(false) }
    val sharedPlayerHolder = remember(context) {
        object {
            var player: ExoPlayer? = null
            fun obtain(): ExoPlayer = player ?: newGalleryExoPlayer(context, handleAudioFocus = false).also { player = it }
            fun pauseIfCreated() {
                player?.pause()
            }
            fun stopAndClearIfCreated() {
                player?.let { p ->
                    p.stop()
                    p.clearMediaItems()
                }
            }
            fun release() {
                player?.release()
                player = null
            }
        }
    }

    DisposableEffect(sharedPlayerHolder) {
        onDispose {
            sharedPlayerHolder.release()
        }
    }

    val handleDismissDragStateChanged: (Long, Boolean) -> Unit = { mediaId, dragging ->
        val player = sharedPlayerHolder.player
        if (dragging) {
            if (player != null &&
                player.currentMediaItem?.mediaId == mediaId.toString() &&
                player.playWhenReady &&
                player.playbackState != Player.STATE_ENDED &&
                player.playbackState != Player.STATE_IDLE
            ) {
                dismissDragResumeVideoId = mediaId
                player.pause()
            }
        } else if (dismissDragResumeVideoId == mediaId) {
            dismissDragResumeVideoId = null
            if (player != null &&
                !heroState.isClosing &&
                !isCoveredByEditor &&
                player.currentMediaItem?.mediaId == mediaId.toString() &&
                player.playbackState != Player.STATE_ENDED &&
                player.playbackState != Player.STATE_IDLE
            ) {
                player.play()
            }
        }
    }

    // The viewer stays mounted under the editor, so its media must not keep playing (or keep a
    // motion photo looping) invisibly underneath it. Remember whether the video was playing when
    // the editor covered the viewer and resume only that state on the way back, so a video the
    // user had paused stays paused after an editor round-trip.
    var savedVideoResumeState by remember { mutableStateOf<SavedVideoResumeState?>(null) }
    LaunchedEffect(isCoveredByEditor) {
        if (isCoveredByEditor) {
            val player = sharedPlayerHolder.player
            val activeMediaId = player?.currentMediaItem?.mediaId?.toLongOrNull()
            if (player != null && activeMediaId != null) {
                savedVideoResumeState = SavedVideoResumeState(
                    mediaId = activeMediaId,
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    playWhenReady = player.isPlaying || player.playWhenReady,
                )
            }
            // Stop and clear media items while covered by the editor so the viewer's ExoPlayer
            // releases hardware decoders and RAM buffers before VideoEditor / Transformer runs.
            sharedPlayerHolder.stopAndClearIfCreated()
            if (state.isMotionPlaying) {
                viewModel.onIntent(MediaViewerIntent.StopMotionPlayback)
            }
        }
    }

    val computedLocalSource = if (sourceRootRect != null && viewportSize.width > 0 && viewportSize.height > 0) {
        sourceRootRect
            ?.translate(-viewerOriginInRoot.x, -viewerOriginInRoot.y)
            ?.takeIf { it.width >= 4f && it.height >= 4f }
    } else {
        null
    }
    heroState.localSourceRect = computedLocalSource
    heroState.localSourceCornerRadii = if (computedLocalSource != null) sourceCornerRadii else ViewerCornerRadii.Zero
    heroState.hasSourceBounds = computedLocalSource != null

    val canRenderContent = state.items.isNotEmpty() && viewportSize.width > 0 && viewportSize.height > 0
    if (canRenderContent && !heroState.enterReady) {
        heroState.enterReady = true
    }

    val latestState by rememberUpdatedState(state)
    val latestOnNavigateBack by rememberUpdatedState(onNavigateBack)
    val latestOnClosingChanged by rememberUpdatedState(onClosingChanged)
    val latestOnDisplayedMediaChanged by rememberUpdatedState(onDisplayedMediaChanged)
    val verticalSystemInsetsPx by rememberUpdatedState(
        with(WindowInsets.systemBarsIgnoringVisibility) {
            getTop(density).toFloat() + getBottom(density).toFloat()
        },
    )

    fun requestHeroDismiss(
        trigger: HeroDismissTrigger? = null,
        predictiveVelocity: Offset = Offset.Zero,
    ) {
        if (heroState.isClosing) return
        heroState.isClosing = true
        latestOnClosingChanged(true)

        val vw = viewportSize.width.toFloat()
        val vh = viewportSize.height.toFloat()
        val snapshotState = latestState
        val currentId = currentDisplayedMediaId ?: snapshotState.currentMedia?.id
        if (snapshotState.items.isEmpty() || vw <= 1f || vh <= 1f || currentId == null) {
            latestOnNavigateBack()
            return
        }

        val currentMedia = snapshotState.items.firstOrNull { it.id == currentId } ?: snapshotState.currentMedia
        val fallbackW = currentMedia?.width?.takeIf { it > 0 }?.toFloat() ?: 0f
        val fallbackH = currentMedia?.height?.takeIf { it > 0 }?.toFloat() ?: 0f

        val startTx: Float
        val startTy: Float
        val startScale: Float
        val startCornerDp: Float
        val startBackdropAlpha: Float
        val mediaW: Float
        val mediaH: Float
        val velX: Float
        val velY: Float
        val wasEntering = heroState.isEnterAnimating

        if (trigger != null) {
            startTx = trigger.translationX
            startTy = trigger.translationY
            startScale = trigger.scale
            startCornerDp = trigger.cornerRadiusDp
            startBackdropAlpha = (1f - trigger.dragProgress).coerceIn(0f, 1f)
            mediaW = trigger.mediaWidth.takeIf { it > 0f } ?: fallbackW
            mediaH = trigger.mediaHeight.takeIf { it > 0f } ?: fallbackH
            velX = trigger.velocityX
            velY = trigger.velocityY
        } else {
            val hasActivePose = activePageHeroSource.mediaId == currentId
            mediaW = if (hasActivePose && activePageHeroSource.mediaWidth > 0f) {
                activePageHeroSource.mediaWidth
            } else {
                fallbackW
            }
            mediaH = if (hasActivePose && activePageHeroSource.mediaHeight > 0f) {
                activePageHeroSource.mediaHeight
            } else {
                fallbackH
            }
            velX = predictiveVelocity.x
            velY = predictiveVelocity.y

            val localTx: Float
            val localTy: Float
            val localScale: Float
            val localCornerDp: Float
            val localDragProgress: Float
            val enterFade: Float

            if (wasEntering) {
                val p = heroState.enterProgress.value
                enterFade = p.coerceIn(0f, 1f)
                val srcRect = heroState.localSourceRect
                if (heroState.hasSourceBounds && srcRect != null) {
                    val fitted = HeroBoundsMath.computeFittedBounds(vw, vh, mediaW, mediaH)
                    val srcTransform = HeroBoundsMath.computeTargetTransform(
                        fittedBounds = fitted,
                        viewportWidth = vw,
                        viewportHeight = vh,
                        targetRect = srcRect.toHeroRect(),
                    )
                    localScale = lerp(srcTransform.scale, 1f, p)
                    localTx = lerp(srcTransform.translationX, 0f, p)
                    localTy = lerp(srcTransform.translationY, 0f, p)
                    localCornerDp = lerp(4f, 0f, enterFade)
                } else {
                    localScale = lerp(0.94f, 1f, p)
                    localTx = 0f
                    localTy = 0f
                    localCornerDp = 0f
                }
                localDragProgress = 0f
            } else if (hasActivePose) {
                localTx = activePageHeroSource.translationX
                localTy = activePageHeroSource.translationY
                localScale = activePageHeroSource.scale
                localCornerDp = activePageHeroSource.cornerRadiusDp
                localDragProgress = activePageHeroSource.dragProgress
                enterFade = 1f
            } else {
                localTx = 0f
                localTy = 0f
                localScale = 1f
                localCornerDp = 0f
                localDragProgress = 0f
                enterFade = 1f
            }

            val pb = heroState.predictiveBackProgress.value.coerceIn(0f, 1f)
            if (pb > 0f) {
                val pbTransform = QingPredictiveBackDefaults.computeTransform(pb, heroState.predictiveBackSwipeEdge)
                val marginPx = with(density) { QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx() }
                val pbTx = pbTransform.shiftDirection * pbTransform.easedProgress *
                    QingPredictiveBackDefaults.computeMaxShiftPx(vw, marginPx)
                val pbTy = QingPredictiveBackDefaults.computeVerticalShiftPx(
                    deltaY = heroState.predictiveBackVerticalDelta.value,
                    containerHeightPx = vh,
                    maxShiftY = QingPredictiveBackDefaults.computeMaxVerticalShiftPx(
                        containerHeightPx = vh,
                        verticalSystemInsetsPx = verticalSystemInsetsPx,
                        marginPx = marginPx,
                    ),
                )
                startScale = localScale * pbTransform.scale
                startTx = localTx * pbTransform.scale + pbTx
                startTy = localTy * pbTransform.scale + pbTy
                startCornerDp = maxOf(localCornerDp, pbTransform.cornerRadiusDp)
                startBackdropAlpha = (enterFade * (1f - localDragProgress) * (1f - pbTransform.easedProgress))
                    .coerceIn(0f, 1f)
            } else {
                startScale = localScale
                startTx = localTx
                startTy = localTy
                startCornerDp = localCornerDp
                startBackdropAlpha = (enterFade * (1f - localDragProgress)).coerceIn(0f, 1f)
            }
        }

        val fittedBounds = HeroBoundsMath.computeFittedBounds(vw, vh, mediaW, mediaH)
        val startClip = if (wasEntering && heroState.hasSourceBounds && heroState.localSourceRect != null &&
            heroState.predictiveBackProgress.value <= 0f
        ) {
            lerp(
                heroState.localSourceRect!!,
                fittedBounds.toComposeRect(),
                heroState.enterProgress.value,
            )
        } else {
            HeroBoundsMath.computeCurrentScreenClipRect(
                fittedBounds = fittedBounds,
                viewportWidth = vw,
                viewportHeight = vh,
                scale = startScale,
                translationX = startTx,
                translationY = startTy,
            ).toComposeRect()
        }

        val targetLocalRect = boundsRegistry?.boundsFor(currentId)
            ?.translate(-viewerOriginInRoot.x, -viewerOriginInRoot.y)
            ?.takeIf { it.width >= 4f && it.height >= 4f }

        heroState.isFadingOutWithoutBounds = targetLocalRect == null
        heroState.closingStartTx = startTx
        heroState.closingStartTy = startTy
        heroState.closingStartScale = startScale
        heroState.closingStartClip = startClip
        heroState.closingStartCornerDp = startCornerDp

        val resolvedTargetTx: Float
        val resolvedTargetTy: Float
        val resolvedTargetScale: Float
        val resolvedTargetClip: androidx.compose.ui.geometry.Rect
        val resolvedTargetCornerRadii: ViewerCornerRadii
        if (targetLocalRect != null) {
            val target = HeroBoundsMath.computeTargetTransform(
                fittedBounds = fittedBounds,
                viewportWidth = vw,
                viewportHeight = vh,
                targetRect = targetLocalRect.toHeroRect(),
            )
            resolvedTargetTx = target.translationX
            resolvedTargetTy = target.translationY
            resolvedTargetScale = target.scale
            resolvedTargetClip = targetLocalRect
            resolvedTargetCornerRadii = boundsRegistry.cornerRadiiFor(currentId)
        } else {
            val driftX = (velX * 0.08f).coerceIn(-vw * 0.18f, vw * 0.18f)
            val extraDown = if (startTy > 10f) 72f else 36f
            val driftY = (velY * 0.08f).coerceIn(-vh * 0.15f, vh * 0.22f) + extraDown
            resolvedTargetTx = startTx + driftX
            resolvedTargetTy = startTy + driftY
            resolvedTargetScale = (startScale * 0.82f).coerceAtLeast(0.55f)
            resolvedTargetClip = HeroBoundsMath.computeCurrentScreenClipRect(
                fittedBounds = fittedBounds,
                viewportWidth = vw,
                viewportHeight = vh,
                scale = resolvedTargetScale,
                translationX = resolvedTargetTx,
                translationY = resolvedTargetTy,
            ).toComposeRect()
            resolvedTargetCornerRadii = ViewerCornerRadii.all(maxOf(startCornerDp, 28f))
        }
        heroState.closingTargetTx = resolvedTargetTx
        heroState.closingTargetTy = resolvedTargetTy
        heroState.closingTargetScale = resolvedTargetScale
        heroState.closingTargetClip = resolvedTargetClip
        heroState.closingTargetCornerRadii = resolvedTargetCornerRadii

        val flingVelX = (velX * 0.50f).coerceIn(-1600f, 1600f)
        val flingVelY = (velY * 0.50f).coerceIn(-1600f, 1600f)

        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            heroState.closingProgress.snapTo(0f)
            heroState.closingMomentum.snapTo(Offset.Zero)
            heroState.closingAlpha.snapTo(1f)
            heroState.closingBackdropAlpha.snapTo(startBackdropAlpha)

            try {
                coroutineScope {
                    launch {
                        heroState.closingProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = QingMotionTokens.heroReturnProgressSpring(),
                        )
                    }
                    if (abs(flingVelX) > 10f || abs(flingVelY) > 10f) {
                        launch {
                            heroState.closingMomentum.animateTo(
                                targetValue = Offset.Zero,
                                animationSpec = QingMotionTokens.heroReturnMomentumSpring(),
                                initialVelocity = Offset(flingVelX, flingVelY),
                            )
                        }
                    }
                    if (targetLocalRect == null) {
                        launch {
                            heroState.closingAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 240, easing = LinearOutSlowInEasing),
                            )
                        }
                    }
                    launch {
                        heroState.closingBackdropAlpha.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 260, easing = LinearOutSlowInEasing),
                        )
                    }
                }
            } finally {
                if (isActive) {
                    latestOnNavigateBack()
                }
            }
        }
    }

    // Frozen at mount: the host recomposes while the library query resolves (and again when the
    // route observation flips), and a stale recomposition must never be able to turn the entrance
    // into a snap mid-flight.
    val skipEnterOnMount = remember { skipEnterAnimation }

    // Deliberately keyed on `enterReady` alone: a recomposition that flips `skipEnterAnimation`
    // after the spring started used to restart this effect and cut the entrance short.
    LaunchedEffect(heroState.enterReady) {
        if (heroState.enterReady && !heroState.isClosing) {
            if (skipEnterOnMount) {
                // Coming back from an editor in a host that remounted the viewer: the grid is
                // covered, so a shared bounds replay from a tile the user cannot see would only
                // flash. Present the surface settled instead.
                heroState.enterProgress.snapTo(1f)
                heroState.isEnterAnimating = false
            } else {
                // The tapped tile can publish its slot on the very frame that opens the viewer. Give
                // it one frame to land so the expansion always grows out of the thumbnail instead
                // of degrading into a plain fade.
                if (!heroState.hasSourceBounds) {
                    val lateSource = boundsRegistry?.boundsFor(state.initialMediaId)
                    if (lateSource != null) {
                        sourceRootRect = lateSource
                        sourceCornerRadii = boundsRegistry.cornerRadiiFor(state.initialMediaId)
                        // Waits for the recomposition that publishes the rect into the hero state.
                        withFrameNanos { }
                    }
                }
                heroState.isEnterAnimating = true
                try {
                    heroState.enterProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = QingMotionTokens.heroEnterSpec(),
                    )
                } finally {
                    heroState.isEnterAnimating = false
                }
            }
        }
    }

    BackHandler(enabled = heroState.isClosing && !isCoveredByEditor) {
        // Swallow duplicate back presses while Hero Return finishes.
    }

    PredictiveBackHandler(
        enabled = !isCoveredByEditor &&
            !state.showExifSheet &&
            state.pendingPermanentDeleteItem == null &&
            state.wallpaperPreviewItem == null &&
            !heroState.isClosing,
    ) { progressFlow ->
        var initialTouchY: Float? = null
        var prevProgress = 0f
        var prevTouchY = 0f
        var prevTimeNanos = 0L
        var lastProgress = 0f
        var lastTouchY = 0f
        var lastTimeNanos = 0L
        var hasEvent = false
        try {
            progressFlow.collect { event ->
                val now = System.nanoTime()
                val progress = event.progress.coerceIn(0f, 1f)
                if (hasEvent) {
                    prevProgress = lastProgress
                    prevTouchY = lastTouchY
                    prevTimeNanos = lastTimeNanos
                }
                lastProgress = progress
                lastTouchY = event.touchY
                lastTimeNanos = now
                hasEvent = true

                heroState.predictiveBackSwipeEdge = event.swipeEdge
                val anchorY = initialTouchY ?: event.touchY.also { initialTouchY = it }
                heroState.predictiveBackProgress.snapTo(progress)
                heroState.predictiveBackVerticalDelta.snapTo(event.touchY - anchorY)
            }
            val anchorY = initialTouchY ?: lastTouchY
            val marginPx = with(density) { QingPredictiveBackDefaults.CARD_MARGIN_DP.dp.toPx() }
            val releaseVelocity = if (hasEvent && prevTimeNanos > 0L) {
                QingPredictiveBackDefaults.computeReleaseVelocity(
                    prevProgress = prevProgress,
                    prevDeltaY = prevTouchY - anchorY,
                    prevTimeNanos = prevTimeNanos,
                    lastProgress = lastProgress,
                    lastDeltaY = lastTouchY - anchorY,
                    lastTimeNanos = lastTimeNanos,
                    swipeEdge = heroState.predictiveBackSwipeEdge,
                    viewportWidthPx = viewportSize.width.toFloat(),
                    viewportHeightPx = viewportSize.height.toFloat(),
                    verticalSystemInsetsPx = verticalSystemInsetsPx,
                    marginPx = marginPx,
                )
            } else {
                Offset.Zero
            }
            requestHeroDismiss(trigger = null, predictiveVelocity = releaseVelocity)
        } catch (cancelled: CancellationException) {
            coroutineScope.launch {
                coroutineScope {
                    launch {
                        heroState.predictiveBackProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                        )
                    }
                    launch {
                        heroState.predictiveBackVerticalDelta.animateTo(
                            targetValue = 0f,
                            animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                        )
                    }
                }
            }
            throw cancelled
        }
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingWrite
        pendingWrite = null
        val resumeTargetId = resumeVideoIdAfterFavoriteWrite
        resumeVideoIdAfterFavoriteWrite = null
        if (pending != null) {
            val player = sharedPlayerHolder.player
            if (player != null && shouldResumeVideoAfterSystemWrite(
                    action = pending.action,
                    targetId = pending.targetId,
                    resumeTargetId = resumeTargetId,
                    currentMediaId = player.currentMediaItem?.mediaId,
                    isClosing = heroState.isClosing,
                    isCoveredByEditor = isCoveredByEditor,
                    playWhenReady = player.playWhenReady,
                    playbackState = player.playbackState,
                )
            ) {
                player.play()
            }
            viewModel.onIntent(
                MediaViewerIntent.SystemWriteCompleted(
                    action = pending.action,
                    targetId = pending.targetId,
                    approved = result.resultCode == Activity.RESULT_OK,
                ),
            )
        }
    }

    if (!view.isInEditMode) {
        val window = view.context.findHostActivity()?.window
        val controller = remember(window, view) { window?.let { WindowCompat.getInsetsController(it, view) } }
        val prevStatusLight = remember(controller) { controller?.isAppearanceLightStatusBars ?: false }
        val prevNavLight = remember(controller) { controller?.isAppearanceLightNavigationBars ?: false }

        LaunchedEffect(controller) {
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        // Collect progress thresholds inside coroutines instead of reading derived state during
        // composition: flipping the system-bar appearance midway through a drag used to trigger a
        // viewer recomposition and a visible hitch at 55% progress.
        LaunchedEffect(
            controller,
            isCoveredByEditor,
            heroState.isClosing,
            prevStatusLight,
            prevNavLight,
        ) {
            snapshotFlow {
                isCoveredByEditor ||
                    heroState.isClosing ||
                    dragDismissProgress > 0.55f ||
                    heroState.predictiveBackProgress.value > 0.55f
            }
                .distinctUntilChanged()
                .collect { showLightSystemBars ->
                    if (showLightSystemBars) {
                        controller?.isAppearanceLightStatusBars = prevStatusLight
                        controller?.isAppearanceLightNavigationBars = prevNavLight
                    } else {
                        controller?.isAppearanceLightStatusBars = false
                        controller?.isAppearanceLightNavigationBars = false
                    }
                }
        }

        LaunchedEffect(
            controller,
            state.showChrome,
            state.showExifSheet,
            isCoveredByEditor,
            state.wallpaperPreviewItem,
        ) {
            snapshotFlow {
                !state.showChrome &&
                    !state.showExifSheet &&
                    !isCoveredByEditor &&
                    state.wallpaperPreviewItem == null &&
                    dragDismissProgress <= 0.05f &&
                    heroState.predictiveBackProgress.value <= 0.05f
            }
                .distinctUntilChanged()
                .collect { hideSystemBars ->
                    if (hideSystemBars) {
                        controller?.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        controller?.show(WindowInsetsCompat.Type.systemBars())
                    }
                }
        }

        DisposableEffect(controller) {
            onDispose {
                controller?.show(WindowInsetsCompat.Type.systemBars())
                controller?.isAppearanceLightStatusBars = prevStatusLight
                controller?.isAppearanceLightNavigationBars = prevNavLight
            }
        }
    }

    // The pager is only created inside the content-ready block below; the
    // effect collector is declared before it, so it reaches the pager
    // through this holder once initialized.
    var pagerStateRef by remember { mutableStateOf<PagerState?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                MediaViewerEffect.CloseViewer -> requestHeroDismiss(trigger = null)

                is MediaViewerEffect.ScrollToPage -> {
                    withTimeoutOrNull(500L) {
                        snapshotFlow {
                            val p = pagerStateRef
                            Triple(latestState.items.size, p?.pageCount ?: 0, p)
                        }.first { (size, count, p) ->
                            p != null && size > effect.pageIndex && count > effect.pageIndex && count == size
                        }
                    }
                    val pager = pagerStateRef
                    if (pager != null && pager.pageCount > 0) {
                        val targetPage = effect.pageIndex.coerceIn(0, (pager.pageCount - 1).coerceAtLeast(0))
                        if (pager.currentPage != targetPage) {
                            pager.scrollToPage(targetPage)
                        }
                    }
                }

                is MediaViewerEffect.LaunchShareChooser -> {
                    val shareIntent = SystemMediaRequests.createShareChooserIntent(
                        items = listOf(effect.item),
                        overrideUris = listOf(effect.shareUri),
                    )
                    if (shareIntent == null || !SystemMediaRequests.launchShareChooserSafely(context, shareIntent)) {
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(resources.getString(R.string.share_prepare_failed))
                        }
                    }
                }

                is MediaViewerEffect.LaunchSystemIntentSender -> {
                    pendingWrite = PendingViewerWrite(effect.action, effect.targetId)
                    resumeVideoIdAfterFavoriteWrite = if (
                        effect.action == ViewerWriteAction.FAVORITE ||
                        effect.action == ViewerWriteAction.UNFAVORITE
                    ) {
                        val player = sharedPlayerHolder.player
                        val wasPlaying = player != null &&
                            player.currentMediaItem?.mediaId == effect.targetId.toString() &&
                            player.playWhenReady &&
                            player.playbackState != Player.STATE_ENDED &&
                            player.playbackState != Player.STATE_IDLE
                        if (wasPlaying) effect.targetId else null
                    } else {
                        null
                    }
                    runCatching {
                        intentSenderLauncher.launch(
                            IntentSenderRequest.Builder(effect.intentSender).build(),
                        )
                    }.onFailure {
                        pendingWrite = null
                        resumeVideoIdAfterFavoriteWrite = null
                        viewModel.onIntent(
                            MediaViewerIntent.SystemWriteCompleted(
                                action = effect.action,
                                targetId = effect.targetId,
                                approved = false,
                            ),
                        )
                    }
                }
                is MediaViewerEffect.CopyToClipboard -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(effect.label, effect.text))
                }
                is MediaViewerEffect.ShowTrashUndoSnackbar -> {
                    val hoistedUndo = onShowClosingTrashUndo
                    val currentItems = viewModel.uiState.value.items
                    val trashedIds = effect.items.mapTo(HashSet()) { it.id }
                    val trashedStillPresent = currentItems.count { it.id in trashedIds }
                    // Reconstruct the pre-trash count so a state update racing the effect
                    // collection cannot make a multi-item viewer look like its last item left.
                    val originalItemCount = currentItems.size + (effect.items.size - trashedStillPresent)
                    if (hoistedUndo != null && shouldHoistTrashUndoSnackbar(
                            currentItemCount = originalItemCount,
                            trashedItemCount = effect.items.size,
                        )
                    ) {
                        hoistedUndo(effect.items)
                    } else {
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            val result = snackbarHostState.showSnackbar(
                                message = resources.getString(R.string.msg_moved_to_trash),
                                actionLabel = resources.getString(R.string.action_undo),
                                duration = SnackbarDuration.Short,
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                viewModel.onIntent(MediaViewerIntent.UndoTrashClicked(effect.items))
                            }
                        }
                    }
                }
                is MediaViewerEffect.ShowMessage -> {
                    val msg = resources.resolveUiMessage(
                        resId = effect.messageRes,
                        arg = effect.arg,
                        isPlural = effect.isPlural,
                    )
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val chromeVisible by remember {
        derivedStateOf {
            state.showChrome &&
                heroState.enterReady &&
                !heroState.isClosing &&
                dragDismissProgress <= 0.02f &&
                heroState.predictiveBackProgress.value <= 0.02f
        }
    }
    val activeLocale = LocalLocale.current.platformLocale

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    val origin = coords.positionInRoot()
                    val size = coords.size
                    if (viewerOriginInRoot != origin) viewerOriginInRoot = origin
                    if (viewportSize != size) viewportSize = size
                }
            }
            .drawBehind {
                val alpha = when {
                    heroState.isClosing -> heroState.closingBackdropAlpha.value
                    !heroState.enterReady -> 0f
                    else -> {
                        val enterFade = if (heroState.isEnterAnimating) {
                            heroState.enterProgress.value.coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        val dragFade = (1f - dragDismissProgress).coerceIn(0f, 1f)
                        val pb = heroState.predictiveBackProgress.value.coerceIn(0f, 1f)
                        val pbEased = QingPredictiveBackDefaults.StandardDecelerateEasing.transform(pb)
                        val pbFade = (1f - pbEased).coerceIn(0f, 1f)
                        (enterFade * dragFade * pbFade).coerceIn(0f, 1f)
                    }
                }.coerceIn(0f, 1f)
                if (alpha > 0.001f) {
                    drawRect(Color.Black.copy(alpha = alpha))
                }
            },
    ) {
        // No full-screen touch absorber here: Compose only routes pointer input to the topmost hit
        // sibling, so the grid underneath already cannot receive these events. A blanket consumer
        // used to mark every change as consumed and could swallow a pager drag before it started.
        if (canRenderContent) {
            // Deliberately not rememberSaveable: restoring a stale numeric page index after the
            // process was killed and the library shifted would show whatever photo now occupies
            // that index. The ViewModel resolves currentIndex from the persisted media id, so a
            // fresh PagerState seeded from it is always authoritative.
            val pagerPageCountState = rememberUpdatedState(state.items.size)
            val pagerState: PagerState = remember {
                PagerState(
                    currentPage = state.currentIndex.coerceIn(0, state.items.lastIndex),
                    currentPageOffsetFraction = 0f,
                    pageCount = { pagerPageCountState.value },
                )
            }
            SideEffect { pagerStateRef = pagerState }

            // Page gating is derived once so page composition never reads the raw pager scroll
            // flags (isScrollInProgress / settledPage) directly inside the pager content lambda.
            val currentPageState = remember(pagerState) { derivedStateOf { pagerState.currentPage } }
            var zoomedPageId by remember(pagerState) { mutableStateOf<Long?>(null) }
            val pagerScrollEnabled = !heroState.isClosing && zoomedPageId == null
            LaunchedEffect(pagerState, pagerScrollEnabled) {
                if (!pagerScrollEnabled && pagerState.currentPageOffsetFraction != 0f) {
                    pagerState.scrollToPage(pagerState.currentPage)
                }
            }
            var preparedVideoPage by remember(pagerState) { mutableIntStateOf(-1) }
            var preparedVideoPlayer by remember(pagerState) { mutableStateOf<ExoPlayer?>(null) }
            var resumeVideoPage by remember(pagerState) { mutableIntStateOf(-1) }

            // Always the latest list: when the current item is deleted, the next
            // item slides into the same index and only the id changes, so pager
            // flows must emit (index, id) pairs to rebind instead of going stale
            // on the state captured when this effect first ran.
            val latestItems by rememberUpdatedState(state.items)
            val latestIsCoveredByEditor by rememberUpdatedState(isCoveredByEditor)

            LaunchedEffect(pagerState) {
                launch {
                    snapshotFlow {
                        pagerState.currentPage to latestItems.getOrNull(pagerState.currentPage)?.id
                    }.collect { (page, mediaId) ->
                        currentDisplayedMediaId = mediaId
                        if (!heroState.isClosing) {
                            dragDismissProgress = 0f
                        }
                    }
                }
                launch {
                    var lastSettledPage = pagerState.settledPage
                    snapshotFlow {
                        pagerState.settledPage to latestItems.getOrNull(pagerState.settledPage)?.id
                    }.collect { (settled, settledMediaId) ->
                        if (shouldDispatchSettledPageChanged(settled, lastSettledPage)) {
                            lastSettledPage = settled
                            viewModel.onIntent(MediaViewerIntent.PageChanged(settled))
                        }
                        if (settledMediaId != null && !heroState.isClosing) {
                            latestOnDisplayedMediaChanged(settledMediaId)
                        }
                    }
                }
                launch {
                    snapshotFlow {
                        val settled = pagerState.settledPage
                        val settledMediaId = latestItems.getOrNull(settled)?.id
                        val pendingListShift = isSettledPagePendingListShift(
                            settledMediaId = settledMediaId,
                            stateCurrentMediaId = latestState.currentMedia?.id,
                        )
                        Triple(
                            settled,
                            settledMediaId,
                            pagerState.isScrollInProgress ||
                                heroState.isClosing ||
                                latestIsCoveredByEditor ||
                                pendingListShift,
                        )
                    }.collectLatest { (settled, _, blocked) ->
                        if (blocked) return@collectLatest
                        // Player preparation stays off the direct composition path: the page keeps
                        // rendering its cached thumbnail until the shared player is ready.
                        val settledItem = latestItems.getOrNull(settled)
                        if (settledItem?.mediaType == MediaType.VIDEO) {
                            withFrameNanos {}
                            if (pagerState.settledPage != settled ||
                                latestItems.getOrNull(settled)?.id != settledItem.id ||
                                isSettledPagePendingListShift(
                                    settledMediaId = latestItems.getOrNull(settled)?.id,
                                    stateCurrentMediaId = latestState.currentMedia?.id,
                                ) ||
                                pagerState.isScrollInProgress ||
                                heroState.isClosing ||
                                latestIsCoveredByEditor
                            ) {
                                return@collectLatest
                            }
                            val player = sharedPlayerHolder.obtain()
                            // Handing the shared player to a new page: when it
                            // still carries a different item, tear its decode
                            // pipeline down first so no frame of the previous
                            // video can render inside the new page's TextureView.
                            if (player.currentMediaItem?.mediaId != settledItem.id.toString()) {
                                player.pause()
                                player.stop()
                                player.clearMediaItems()
                            }
                            preparedVideoPlayer = player
                            preparedVideoPage = settled
                        } else {
                            sharedPlayerHolder.player?.let { player ->
                                player.pause()
                                player.stop()
                                player.clearMediaItems()
                            }
                            preparedVideoPlayer = null
                            preparedVideoPage = -1
                        }
                    }
                }
                launch {
                    snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
                        if (scrolling) {
                            if (latestState.isMotionPlaying) {
                                viewModel.onIntent(MediaViewerIntent.StopMotionPlayback)
                            }
                            // Only pause on drag start; the surface is unbound once the page settles,
                            // so the gesture never tears down the AndroidView mid-swipe.
                            resumeVideoPage = if (sharedPlayerHolder.player?.isPlaying == true) {
                                preparedVideoPage
                            } else {
                                -1
                            }
                            sharedPlayerHolder.pauseIfCreated()
                            if (heroState.isEnterAnimating && !heroState.isClosing) {
                                heroState.enterProgress.snapTo(1f)
                                heroState.isEnterAnimating = false
                            }
                        } else if (resumeVideoPage >= 0) {
                            // Swipe snapped back onto the same video page: pick playback back up.
                            val resumePage = resumeVideoPage
                            resumeVideoPage = -1
                            val player = preparedVideoPlayer
                            if (player != null &&
                                preparedVideoPage == resumePage &&
                                pagerState.settledPage == resumePage &&
                                !heroState.isClosing
                            ) {
                                player.play()
                            }
                        }
                    }
                }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = pagerScrollEnabled,
                key = { page -> state.items.getOrNull(page)?.id ?: (-page.toLong() - 1L) },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = state.items.getOrNull(page) ?: return@HorizontalPager
                val isCurrent = page == currentPageState.value
                // Playback ownership follows the prepared page, not currentPage:
                // currentPage flips mid-drag past the halfway point, which used
                // to unmount the outgoing page's TextureView mid-swipe. Until
                // the pager settles, the old page keeps its paused frame sliding
                // out and the new page keeps showing its first-frame thumbnail.
                val isPreparedVideoPage = item.mediaType == MediaType.VIDEO && preparedVideoPage == page
                val pageExoPlayer = if (isPreparedVideoPage) preparedVideoPlayer else null
                val isVideoPlayerPending = item.mediaType == MediaType.VIDEO && pageExoPlayer == null
                val isCurrentVideoPage = isPreparedVideoPage && !isCoveredByEditor
                val isMotionOwner = isCurrent && item.id == state.currentMotionMediaId
                ZoomableMediaPage(
                    media = item,
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds(),
                    isActivePage = isCurrent,
                    isVideoPlaybackActive = isCurrentVideoPage,
                    isVideoPlayerPending = isVideoPlayerPending,
                    sharedExoPlayer = pageExoPlayer,
                    isPagerScrolling = { pagerState.isScrollInProgress },
                    isMuted = state.isMuted,
                    autoPlayVideo = true,
                    isAutoPlayReady = true,
                    resumePositionMs = savedVideoResumeState?.takeIf { it.mediaId == item.id }?.positionMs,
                    resumePlayWhenReady = savedVideoResumeState?.takeIf { it.mediaId == item.id }?.playWhenReady,
                    onResumeStateConsumed = {
                        if (savedVideoResumeState?.mediaId == item.id) {
                            savedVideoResumeState = null
                        }
                    },
                    showChrome = chromeVisible,
                    onToggleChrome = { viewModel.onIntent(MediaViewerIntent.ToggleChrome) },
                    onToggleMute = { viewModel.onIntent(MediaViewerIntent.ToggleMute) },
                    onDragDismissProgress = { progress ->
                        if (isCurrent && !heroState.isClosing) {
                            dragDismissProgress = progress
                        }
                    },
                    onDismissDragStateChanged = { dragging ->
                        if (isCurrent) {
                            handleDismissDragStateChanged(item.id, dragging)
                        }
                    },
                    onDismiss = { requestHeroDismiss(trigger = null) },
                    onCommitHeroDismiss = { trigger ->
                        if (isCurrent) {
                            requestHeroDismiss(trigger = trigger)
                        }
                    },
                    onOpenExifSheet = { viewModel.onIntent(MediaViewerIntent.OpenExifSheet) },
                    isMotionPhoto = isMotionOwner && state.isCurrentMotionPhoto,
                    motionPreviewFile = if (isMotionOwner) state.motionPreviewFile else null,
                    isMotionPlaying = isMotionOwner && state.isMotionPlaying,
                    motionLoop = state.isMotionLoop,
                    onMotionLongPressStart = {
                        viewModel.onIntent(MediaViewerIntent.StartMotionHoldPlayback)
                    },
                    onMotionLongPressEnd = {
                        viewModel.onIntent(MediaViewerIntent.StopMotionPlayback)
                    },
                    onMotionPlaybackFinished = {
                        viewModel.onIntent(MediaViewerIntent.StopMotionPlayback)
                    },
                    heroTransition = heroState,
                    activePageHeroSource = activePageHeroSource,
                    isClosing = heroState.isClosing,
                    onZoomedStateChanged = { zoomed ->
                        if (zoomed) {
                            if (isCurrent) zoomedPageId = item.id
                        } else if (zoomedPageId == item.id) {
                            zoomedPageId = null
                        }
                    },
                )
            }
        }

        if (!heroState.isClosing) {
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(MotionScheme.expressive().fastEffectsSpec()) + slideInVertically(
                    animationSpec = MotionScheme.expressive().defaultSpatialSpec(),
                    initialOffsetY = { -it / 2 },
                ),
                exit = fadeOut(MotionScheme.expressive().fastEffectsSpec()) + slideOutVertically(
                    animationSpec = MotionScheme.expressive().fastSpatialSpec(),
                    targetOffsetY = { -it / 2 },
                ),
                modifier = Modifier
                    .align(Alignment.TopCenter),
            ) {
                val current = state.currentMedia
                val dateText = remember(current?.effectiveDateMillis, activeLocale) {
                    current?.let {
                        ExifFormatter.formatCompactDateTime(
                            epochMillis = it.effectiveDateMillis,
                            locale = activeLocale,
                        )
                    }.orEmpty()
                }
                QingDarkOverlayTheme {
                    ViewerTopOverlayBar(
                        dateText = dateText,
                        isMotionPhoto = state.isCurrentMotionPhoto,
                        isMotionPlaying = state.isMotionPlaying,
                        isImage = current?.mediaType == MediaType.IMAGE,
                        showOverflowMenu = !state.isTrashViewer &&
                            (current?.mediaType == MediaType.IMAGE || state.isCurrentMotionPhoto),
                        onBackClick = { requestHeroDismiss(trigger = null) },
                        onToggleMotionPlay = { viewModel.onIntent(MediaViewerIntent.ToggleMotionPlayback) },
                        onSetWallpaperClick = { viewModel.onIntent(MediaViewerIntent.SetWallpaperClicked) },
                        onExportMotionVideoClick = { viewModel.onIntent(MediaViewerIntent.ExportMotionVideoClicked) },
                        onExtractStillFrameClick = { viewModel.onIntent(MediaViewerIntent.ExtractStillFrameClicked) },
                    )
                }
            }

            AnimatedVisibility(
                visible = chromeVisible && state.currentMedia != null,
                enter = viewerBottomOverlayEnter(),
                exit = viewerBottomOverlayExit(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            ) {
                val current = state.currentMedia
                if (current != null) {
                    QingDarkOverlayTheme {
                        if (state.isTrashViewer) {
                            ViewerTrashBottomCapsule(
                                onRestoreClick = { viewModel.onIntent(MediaViewerIntent.RestoreCurrentClicked) },
                                onDeleteForeverClick = {
                                    viewModel.onIntent(MediaViewerIntent.DeleteForeverCurrentClicked)
                                },
                            )
                        } else {
                            ViewerBottomActionCapsule(
                                isFavorite = current.isFavorite,
                                isImage = current.mediaType == MediaType.IMAGE,
                                onShareClick = { viewModel.onIntent(MediaViewerIntent.ShareCurrentClicked) },
                                onFavoriteClick = {
                                    viewModel.onIntent(MediaViewerIntent.ToggleFavoriteCurrentClicked)
                                },
                                onTrashClick = { viewModel.onIntent(MediaViewerIntent.TrashCurrentClicked) },
                                onEditClick = { onEditMedia(current.id, current.mediaType) },
                            )
                        }
                    }
                }
            }
        }

        val previewVisible = state.wallpaperPreviewItem != null
        val wallpaperVisibilityState = remember { MutableTransitionState(false) }
        wallpaperVisibilityState.targetState = previewVisible
        var lastWallpaperPreviewItem by remember { mutableStateOf<MediaItem?>(null) }

        LaunchedEffect(
            state.wallpaperPreviewItem,
            wallpaperVisibilityState.currentState,
            wallpaperVisibilityState.targetState,
        ) {
            val active = state.wallpaperPreviewItem
            if (active != null) {
                lastWallpaperPreviewItem = active
            } else if (!wallpaperVisibilityState.currentState && !wallpaperVisibilityState.targetState) {
                lastWallpaperPreviewItem = null
            }
        }

        AnimatedVisibility(
            visibleState = wallpaperVisibilityState,
            enter = fadeIn(MotionScheme.expressive().fastEffectsSpec()),
            exit = fadeOut(MotionScheme.expressive().fastEffectsSpec()),
            modifier = Modifier.fillMaxSize(),
        ) {
            val previewMedia = state.wallpaperPreviewItem ?: lastWallpaperPreviewItem
            if (previewMedia != null) {
                QingDarkOverlayTheme {
                    WallpaperPreviewOverlay(
                        media = previewMedia,
                        isApplying = isApplyingWallpaper,
                        isPreviewActive = previewVisible,
                        onApplyWallpaper = { flags, crop ->
                            if (isApplyingWallpaper) return@WallpaperPreviewOverlay
                            isApplyingWallpaper = true
                            coroutineScope.launch {
                                try {
                                    when (
                                        WallpaperSetter.applyWallpaper(
                                            context = context,
                                            item = previewMedia,
                                            flags = flags,
                                            cropRect = crop,
                                            dispatchers = DefaultDispatcherProvider,
                                        )
                                    ) {
                                        WallpaperApplyResult.Success -> {
                                            viewModel.onIntent(MediaViewerIntent.CloseWallpaperPreview)
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                        }

                                        WallpaperApplyResult.FallbackToSystemChooser -> {
                                            viewModel.onIntent(MediaViewerIntent.CloseWallpaperPreview)
                                            val launched = WallpaperSetter.launchSystemWallpaperChooser(
                                                context = context,
                                                item = previewMedia,
                                            )
                                            if (!launched) {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(
                                                    resources.getString(R.string.wallpaper_set_failed),
                                                )
                                            }
                                        }
                                    }
                                } finally {
                                    isApplyingWallpaper = false
                                }
                            }
                        },
                        onDismiss = {
                            if (!isApplyingWallpaper) {
                                viewModel.onIntent(MediaViewerIntent.CloseWallpaperPreview)
                            }
                        },
                    )
                }
            }
        }

        if (!heroState.isClosing) {
            QingDarkOverlayTheme {
                QingM3eSnackbarHost(
                    hostState = snackbarHostState,
                    bottomClearance = if (chromeVisible && state.wallpaperPreviewItem == null) 88.dp else 18.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp),
                )
            }
        }

        // Allow pre-warming once the enter hero animation settles; ExifInfoBottomSheet waits until
        // metadata arrives so it warms the real cards and histogram instead of just the spinner.
        var exifPrewarmReady by remember { mutableStateOf(false) }
        LaunchedEffect(canRenderContent, heroState.isEnterAnimating) {
            if (canRenderContent && !heroState.isEnterAnimating && !exifPrewarmReady) {
                kotlinx.coroutines.delay(180L)
                exifPrewarmReady = true
            }
        }

        // In-window EXIF sheet so rapid fling-down immediately hands back gesture ownership
        // back to MediaViewerScreen's PredictiveBackHandler without a lingering Dialog window.
        ExifInfoBottomSheet(
            visible = state.showExifSheet,
            metadata = state.currentExif,
            isLoading = state.isLoadingExif,
            prewarm = exifPrewarmReady && !heroState.isClosing && !isCoveredByEditor,
            showHistogramPlaceholder = state.showExifHistogramPlaceholder,
            onCopyPath = { text ->
                viewModel.onIntent(MediaViewerIntent.CopyTextClicked(text))
            },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.CloseExifSheet) },
        )
    }


    state.pendingPermanentDeleteItem?.let { item ->
        PermanentDeleteConfirmDialog(
            items = listOf(item),
            onConfirm = { viewModel.onIntent(MediaViewerIntent.ConfirmPermanentDeleteCurrentClicked) },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.DismissPermanentDeleteDialog) },
        )
    }
}

private data class SavedVideoResumeState(
    val mediaId: Long,
    val positionMs: Long,
    val playWhenReady: Boolean,
)
