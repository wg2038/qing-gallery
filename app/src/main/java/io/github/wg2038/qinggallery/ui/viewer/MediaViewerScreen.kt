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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import io.github.wg2038.qinggallery.ui.security.findHostActivity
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
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import io.github.wg2038.qinggallery.ui.viewer.components.ActivePageHeroSource
import io.github.wg2038.qinggallery.ui.viewer.components.ExifInfoBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.HeroDismissTrigger
import io.github.wg2038.qinggallery.ui.viewer.components.HeroViewerTransitionState
import io.github.wg2038.qinggallery.ui.viewer.components.SharePrivacyBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerBottomActionCapsule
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class PendingViewerWrite(
    val action: ViewerWriteAction,
    val targetId: Long,
)

/**
 * Immersive fullscreen media viewer hosted as a top-level transparent overlay with M3E
 * shared-bounds enter, real-time drag-to-dismiss reveal over the live underlying grid,
 * predictive back tracking, and spring Hero Return to the active page's visible slot.
 */
@Composable
fun MediaViewerScreen(
    viewModel: MediaViewerViewModel,
    onNavigateBack: () -> Unit,
    onEditMedia: (Long, MediaType) -> Unit,
    modifier: Modifier = Modifier,
    skipEnterAnimation: Boolean = false,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val density = LocalDensity.current
    val view = LocalView.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val boundsRegistry = LocalViewerBoundsRegistry.current

    val initialSourceRootRect = remember(state.initialMediaId) {
        boundsRegistry?.boundsFor(state.initialMediaId)
    }
    var viewerOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val heroState = remember { HeroViewerTransitionState() }
    val activePageHeroSource = remember { ActivePageHeroSource() }

    var dragDismissProgress by remember { mutableFloatStateOf(0f) }
    var currentDisplayedMediaId by remember { mutableStateOf<Long?>(null) }
    var pendingWrite by remember { mutableStateOf<PendingViewerWrite?>(null) }
    var pendingVaultMove by remember { mutableStateOf<PendingVaultMove?>(null) }
    var isApplyingWallpaper by remember { mutableStateOf(false) }
    val sharedPlayerHolder = remember(context) {
        object {
            var player: ExoPlayer? = null
            fun obtain(): ExoPlayer = player ?: newGalleryExoPlayer(context).also { player = it }
            fun pauseIfCreated() {
                player?.pause()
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

    val computedLocalSource = if (initialSourceRootRect != null && viewportSize.width > 0 && viewportSize.height > 0) {
        initialSourceRootRect
            .translate(-viewerOriginInRoot.x, -viewerOriginInRoot.y)
            .takeIf { it.width >= 4f && it.height >= 4f }
    } else {
        null
    }
    heroState.localSourceRect = computedLocalSource
    heroState.hasSourceBounds = computedLocalSource != null

    val canRenderContent = state.items.isNotEmpty() && viewportSize.width > 0 && viewportSize.height > 0
    if (canRenderContent && !heroState.enterReady) {
        heroState.enterReady = true
    }

    val activeTargetMediaId = currentDisplayedMediaId ?: state.currentMedia?.id

    fun requestHeroDismiss(trigger: HeroDismissTrigger? = null) {
        if (heroState.isClosing) return
        heroState.isClosing = true

        val vw = viewportSize.width.toFloat()
        val vh = viewportSize.height.toFloat()
        val currentId = activeTargetMediaId
        if (state.items.isEmpty() || vw <= 1f || vh <= 1f || currentId == null) {
            boundsRegistry?.hiddenMediaId = null
            onNavigateBack()
            return
        }

        val currentMedia = state.items.firstOrNull { it.id == currentId } ?: state.currentMedia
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
            velX = 0f
            velY = 0f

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
                    maxShiftY = QingPredictiveBackDefaults.computeMaxShiftPx(vh, marginPx),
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
        boundsRegistry?.hiddenMediaId = if (targetLocalRect != null) currentId else null

        coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            heroState.closingTx.snapTo(startTx)
            heroState.closingTy.snapTo(startTy)
            heroState.closingScale.snapTo(startScale)
            heroState.closingClipRect.snapTo(startClip)
            heroState.closingCornerDp.snapTo(startCornerDp)
            heroState.closingAlpha.snapTo(1f)
            heroState.closingBackdropAlpha.snapTo(startBackdropAlpha)

            try {
                if (targetLocalRect != null) {
                    val target = HeroBoundsMath.computeTargetTransform(
                        fittedBounds = fittedBounds,
                        viewportWidth = vw,
                        viewportHeight = vh,
                        targetRect = targetLocalRect.toHeroRect(),
                    )
                    coroutineScope {
                        launch {
                            heroState.closingTx.animateTo(
                                targetValue = target.translationX,
                                animationSpec = QingMotionTokens.heroReturnFloatSpring(visibilityThreshold = 2f),
                                initialVelocity = velX,
                            )
                        }
                        launch {
                            heroState.closingTy.animateTo(
                                targetValue = target.translationY,
                                animationSpec = QingMotionTokens.heroReturnFloatSpring(visibilityThreshold = 2f),
                                initialVelocity = velY,
                            )
                        }
                        launch {
                            heroState.closingScale.animateTo(
                                targetValue = target.scale,
                                animationSpec = QingMotionTokens.heroReturnFloatSpring(visibilityThreshold = 0.01f),
                            )
                        }
                        launch {
                            heroState.closingClipRect.animateTo(
                                targetValue = targetLocalRect,
                                animationSpec = QingMotionTokens.HeroReturnRectSpring,
                            )
                        }
                        launch {
                            heroState.closingCornerDp.animateTo(
                                targetValue = 0f,
                                animationSpec = QingMotionTokens.heroReturnFloatSpring(visibilityThreshold = 2f),
                            )
                        }
                        launch {
                            heroState.closingBackdropAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 150, easing = LinearOutSlowInEasing),
                            )
                        }
                    }
                } else {
                    val driftX = (velX * 0.08f).coerceIn(-vw * 0.18f, vw * 0.18f)
                    val extraDown = if (startTy > 10f) 72f else 36f
                    val driftY = (velY * 0.08f).coerceIn(-vh * 0.15f, vh * 0.22f) + extraDown
                    val targetTx = startTx + driftX
                    val targetTy = startTy + driftY
                    val targetScale = (startScale * 0.82f).coerceAtLeast(0.55f)
                    val targetClip = HeroBoundsMath.computeCurrentScreenClipRect(
                        fittedBounds = fittedBounds,
                        viewportWidth = vw,
                        viewportHeight = vh,
                        scale = targetScale,
                        translationX = targetTx,
                        translationY = targetTy,
                    ).toComposeRect()

                    coroutineScope {
                        launch {
                            heroState.closingTx.animateTo(
                                targetValue = targetTx,
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                initialVelocity = velX,
                            )
                        }
                        launch {
                            heroState.closingTy.animateTo(
                                targetValue = targetTy,
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                                initialVelocity = velY,
                            )
                        }
                        launch {
                            heroState.closingScale.animateTo(
                                targetValue = targetScale,
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            )
                        }
                        launch {
                            heroState.closingClipRect.animateTo(
                                targetValue = targetClip,
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            )
                        }
                        launch {
                            heroState.closingCornerDp.animateTo(
                                targetValue = maxOf(startCornerDp, 28f),
                                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
                            )
                        }
                        launch {
                            heroState.closingAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 160, easing = LinearOutSlowInEasing),
                            )
                        }
                        launch {
                            heroState.closingBackdropAlpha.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(durationMillis = 160, easing = LinearOutSlowInEasing),
                            )
                        }
                    }
                }
            } finally {
                if (isActive) {
                    boundsRegistry?.hiddenMediaId = null
                    onNavigateBack()
                }
            }
        }
    }

    // Deliberately keyed on `enterReady` alone: a recomposition that flips `skipEnterAnimation`
    // after the spring started used to restart this effect and cut the entrance short.
    LaunchedEffect(heroState.enterReady) {
        if (heroState.enterReady && !heroState.isClosing) {
            if (skipEnterAnimation) {
                // Coming back from an editor: the grid is covered, so a shared bounds replay from a
                // tile the user cannot see would only flash. Present the surface settled instead.
                heroState.enterProgress.snapTo(1f)
                heroState.isEnterAnimating = false
            } else {
                heroState.isEnterAnimating = true
                try {
                    if (heroState.hasSourceBounds) {
                        heroState.enterProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = QingMotionTokens.sharedBoundsSpring(),
                        )
                    } else {
                        heroState.enterProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = QingMotionTokens.spatialNoBouncy(),
                        )
                    }
                } finally {
                    heroState.isEnterAnimating = false
                }
            }
        }
    }

    LaunchedEffect(activeTargetMediaId, heroState.enterReady) {
        if (heroState.enterReady && !heroState.isClosing) {
            boundsRegistry?.hiddenMediaId = activeTargetMediaId
        }
    }

    DisposableEffect(boundsRegistry) {
        onDispose {
            if (boundsRegistry?.isViewerActive != true) {
                boundsRegistry?.hiddenMediaId = null
            }
        }
    }

    BackHandler(enabled = heroState.isClosing) {
        // Swallow duplicate back presses while Hero Return finishes.
    }

    PredictiveBackHandler(
        enabled = !state.showExifSheet &&
            !state.showShareSheet &&
            !state.showPinSetupForVault &&
            state.pendingPermanentDeleteItem == null &&
            state.wallpaperPreviewItem == null &&
            !heroState.isClosing,
    ) { progressFlow ->
        var initialTouchY: Float? = null
        try {
            progressFlow.collect { event ->
                heroState.predictiveBackSwipeEdge = event.swipeEdge
                val anchorY = initialTouchY ?: event.touchY.also { initialTouchY = it }
                heroState.predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
                heroState.predictiveBackVerticalDelta.snapTo(event.touchY - anchorY)
            }
            requestHeroDismiss(trigger = null)
        } catch (cancelled: CancellationException) {
            coroutineScope.launch {
                coroutineScope {
                    launch {
                        heroState.predictiveBackProgress.animateTo(
                            targetValue = 0f,
                            animationSpec = QingMotionTokens.spatialNoBouncy(),
                        )
                    }
                    launch {
                        heroState.predictiveBackVerticalDelta.animateTo(
                            targetValue = 0f,
                            animationSpec = QingMotionTokens.spatialNoBouncy(),
                        )
                    }
                }
            }
            throw cancelled
        }
    }

    val vaultDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingVaultMove
        pendingVaultMove = null
        if (pending != null) {
            viewModel.onIntent(
                MediaViewerIntent.VaultMoveCompleted(
                    pending = pending,
                    approved = result.resultCode == Activity.RESULT_OK,
                ),
            )
        }
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = pendingWrite
        pendingWrite = null
        if (pending != null) {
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

        val showLightSystemBars = heroState.isClosing ||
            dragDismissProgress > 0.55f ||
            heroState.predictiveBackProgress.value > 0.55f

        LaunchedEffect(controller, showLightSystemBars, prevStatusLight, prevNavLight) {
            if (showLightSystemBars) {
                controller?.isAppearanceLightStatusBars = prevStatusLight
                controller?.isAppearanceLightNavigationBars = prevNavLight
            } else {
                controller?.isAppearanceLightStatusBars = false
                controller?.isAppearanceLightNavigationBars = false
            }
        }

        DisposableEffect(controller) {
            onDispose {
                controller?.isAppearanceLightStatusBars = prevStatusLight
                controller?.isAppearanceLightNavigationBars = prevNavLight
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                MediaViewerEffect.CloseViewer -> requestHeroDismiss(trigger = null)

                is MediaViewerEffect.LaunchShareChooser -> {
                    val shareIntent = SystemMediaRequests.createShareChooserIntent(
                        items = listOf(effect.item),
                        chooserTitle = resources.getString(R.string.share_chooser_title),
                        overrideUris = listOf(effect.shareUri),
                    )
                    if (shareIntent != null) context.startActivity(shareIntent)
                }

                is MediaViewerEffect.LaunchSystemIntentSender -> {
                    pendingWrite = PendingViewerWrite(effect.action, effect.targetId)
                    intentSenderLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
                is MediaViewerEffect.LaunchVaultDeleteIntentSender -> {
                    pendingVaultMove = effect.pending
                    vaultDeleteLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
                is MediaViewerEffect.CopyToClipboard -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(effect.label, effect.text))
                }
                is MediaViewerEffect.ShowTrashUndoSnackbar -> {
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
    val activeLocale = resources.configuration.locales.let { locales ->
        if (!locales.isEmpty) locales[0] else Locale.getDefault()
    }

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
            val pagerState = rememberPagerState(
                initialPage = state.currentIndex.coerceIn(0, state.items.lastIndex),
                pageCount = { state.items.size },
            )

            // Page gating is derived once so page composition never reads the raw pager scroll
            // flags (isScrollInProgress / settledPage) directly inside the pager content lambda.
            val currentPageState = remember(pagerState) { derivedStateOf { pagerState.currentPage } }
            var preparedVideoPage by remember(pagerState) { mutableIntStateOf(-1) }
            var preparedVideoPlayer by remember(pagerState) { mutableStateOf<ExoPlayer?>(null) }
            var resumeVideoPage by remember(pagerState) { mutableIntStateOf(-1) }

            LaunchedEffect(pagerState) {
                launch {
                    snapshotFlow { pagerState.currentPage }.collect { page ->
                        currentDisplayedMediaId = state.items.getOrNull(page)?.id
                        if (!heroState.isClosing) {
                            dragDismissProgress = 0f
                        }
                    }
                }
                launch {
                    snapshotFlow { pagerState.settledPage }.collect { settled ->
                        viewModel.onIntent(MediaViewerIntent.PageChanged(settled))
                        // Player preparation stays off the direct composition path: the page keeps
                        // rendering its cached thumbnail until the shared player is ready.
                        val settledItem = state.items.getOrNull(settled)
                        if (settledItem?.mediaType == MediaType.VIDEO) {
                            withFrameNanos {}
                            preparedVideoPlayer = sharedPlayerHolder.obtain()
                            preparedVideoPage = settled
                        } else {
                            sharedPlayerHolder.pauseIfCreated()
                            preparedVideoPlayer = null
                            preparedVideoPage = -1
                        }
                    }
                }
                launch {
                    snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
                        if (scrolling) {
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
                userScrollEnabled = !heroState.isClosing,
                key = { page -> state.items[page].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = state.items[page]
                val isCurrent = page == currentPageState.value
                // currentPage only: a drag never flips this flag, so the AndroidView stays mounted
                // for the whole gesture and is only rebound once the pager actually settles.
                val isCurrentVideoPage = item.mediaType == MediaType.VIDEO && isCurrent
                val pageExoPlayer =
                    if (isCurrentVideoPage && preparedVideoPage == page) preparedVideoPlayer else null
                val isVideoPlayerPending = isCurrentVideoPage && pageExoPlayer == null
                ZoomableMediaPage(
                    media = item,
                    isActivePage = isCurrent,
                    isVideoPlaybackActive = isCurrentVideoPage,
                    isVideoPlayerPending = isVideoPlayerPending,
                    sharedExoPlayer = pageExoPlayer,
                    isPagerScrolling = { pagerState.isScrollInProgress },
                    isMuted = state.isMuted,
                    autoPlayVideo = state.autoPlayVideo,
                    showChrome = chromeVisible,
                    onToggleChrome = { viewModel.onIntent(MediaViewerIntent.ToggleChrome) },
                    onToggleMute = { viewModel.onIntent(MediaViewerIntent.ToggleMute) },
                    onDragDismissProgress = { progress ->
                        if (isCurrent && !heroState.isClosing) {
                            dragDismissProgress = progress
                        }
                    },
                    onDismiss = { requestHeroDismiss(trigger = null) },
                    onCommitHeroDismiss = { trigger ->
                        if (isCurrent) {
                            requestHeroDismiss(trigger = trigger)
                        }
                    },
                    onOpenExifSheet = { viewModel.onIntent(MediaViewerIntent.OpenExifSheet) },
                    isMotionPhoto = isCurrent && state.isCurrentMotionPhoto,
                    motionPreviewFile = if (isCurrent) state.motionPreviewFile else null,
                    isMotionPlaying = isCurrent && state.isMotionPlaying,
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
                )
            }
        }

        if (!heroState.isClosing) {
            // Same entrance as the floating gallery nav bar: a low-bounce vertical settle, so the
            // chrome arrives instead of blinking in.
            AnimatedVisibility(
                visible = chromeVisible,
                enter = fadeIn(QingMotionTokens.effectsDefault()) + slideInVertically(
                    animationSpec = QingMotionTokens.OffsetExpressiveSpring,
                    initialOffsetY = { -it / 2 },
                ),
                exit = fadeOut(QingMotionTokens.effectsFast()) + slideOutVertically(
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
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
                        showOverflowMenu = !state.isTrashViewer,
                        onBackClick = { requestHeroDismiss(trigger = null) },
                        onToggleMotionPlay = { viewModel.onIntent(MediaViewerIntent.ToggleMotionPlayback) },
                        onSetWallpaperClick = { viewModel.onIntent(MediaViewerIntent.SetWallpaperClicked) },
                        onExportMotionVideoClick = { viewModel.onIntent(MediaViewerIntent.ExportMotionVideoClicked) },
                        onExtractStillFrameClick = { viewModel.onIntent(MediaViewerIntent.ExtractStillFrameClicked) },
                        onMoveToVaultClick = { viewModel.onIntent(MediaViewerIntent.MoveCurrentToVaultClicked) },
                    )
                }
            }

            AnimatedVisibility(
                visible = chromeVisible && state.currentMedia != null,
                enter = fadeIn(QingMotionTokens.effectsDefault()) + slideInVertically(
                    animationSpec = QingMotionTokens.OffsetExpressiveSpring,
                    initialOffsetY = { it / 2 },
                ) + scaleIn(
                    initialScale = 0.92f,
                    animationSpec = QingMotionTokens.spatialFast(),
                ),
                exit = fadeOut(QingMotionTokens.effectsFast()) + slideOutVertically(
                    animationSpec = QingMotionTokens.spatialNoBouncy(),
                    targetOffsetY = { it },
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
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
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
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
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = if (chromeVisible && state.wallpaperPreviewItem == null) 88.dp else 18.dp,
                        ),
                )
            }
        }
    }

    if (state.showShareSheet) {
        SharePrivacyBottomSheet(
            stripMetadata = state.stripExifOnShare,
            onStripToggleChanged = { strip ->
                viewModel.onIntent(MediaViewerIntent.StripExifShareChanged(strip))
            },
            onConfirmShare = { viewModel.onIntent(MediaViewerIntent.ConfirmShareClicked) },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.CloseShareSheet) },
        )
    }

    if (state.showExifSheet) {
        ExifInfoBottomSheet(
            metadata = state.currentExif,
            isLoading = state.isLoadingExif,
            onCopyPath = { text ->
                viewModel.onIntent(MediaViewerIntent.CopyTextClicked(text))
            },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.CloseExifSheet) },
        )
    }

    if (state.showPinSetupForVault) {
        PinSetupDialog(
            isChangingExisting = false,
            onPinConfirmed = { pin -> viewModel.onIntent(MediaViewerIntent.PinConfiguredForVault(pin)) },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.DismissVaultPinSetup) },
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
