package io.github.wg2038.qinggallery.ui.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingDarkOverlayTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.components.ManageMediaPromptDialog
import io.github.wg2038.qinggallery.ui.components.QingM3eSnackbarHost
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import io.github.wg2038.qinggallery.ui.viewer.components.ExifInfoBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.SharePrivacyBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerBottomActionCapsule
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerTopOverlayBar
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperApplyResult
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperPreviewOverlay
import io.github.wg2038.qinggallery.ui.viewer.components.WallpaperSetter
import io.github.wg2038.qinggallery.ui.viewer.components.ZoomableMediaPage
import kotlinx.coroutines.launch
import java.util.Locale

private data class PendingViewerWrite(
    val action: ViewerWriteAction,
    val targetId: Long,
)

/**
 * Immersive fullscreen media viewer supporting shared-element transitions, drag-to-dismiss,
 * conflict-free zoom/pan/pager gestures, embedded Media3 video playback, and swipe-up EXIF details.
 */
@Composable
fun MediaViewerScreen(
    viewModel: MediaViewerViewModel,
    onNavigateBack: () -> Unit,
    onEditMedia: (Long, MediaType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val view = LocalView.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var dragDismissProgress by remember { mutableFloatStateOf(0f) }
    var pendingWrite by remember { mutableStateOf<PendingViewerWrite?>(null) }
    var pendingVaultMove by remember { mutableStateOf<PendingVaultMove?>(null) }
    var isApplyingWallpaper by remember { mutableStateOf(false) }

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
        DisposableEffect(Unit) {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val prevStatusLight = controller?.isAppearanceLightStatusBars ?: false
            val prevNavLight = controller?.isAppearanceLightNavigationBars ?: false
            controller?.isAppearanceLightStatusBars = false
            controller?.isAppearanceLightNavigationBars = false
            onDispose {
                controller?.isAppearanceLightStatusBars = prevStatusLight
                controller?.isAppearanceLightNavigationBars = prevNavLight
            }
        }
    }

    // Only intercept system back when the EXIF sheet is open; normal fullscreen viewing
    // delegates directly to NavHost's native predictive back SeekableTransitionState.
    BackHandler(enabled = state.showExifSheet) {
        viewModel.onIntent(MediaViewerIntent.CloseExifSheet)
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                MediaViewerEffect.CloseViewer -> onNavigateBack()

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
                MediaViewerEffect.LaunchManageMediaSettings -> {
                    SystemMediaRequests.launchManageMediaSettings(context)
                }
                is MediaViewerEffect.ShowMessage -> {
                    val msg = effect.arg?.let { resources.getString(effect.messageRes, it) }
                        ?: resources.getString(effect.messageRes)
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val backdropAlpha = (1f - dragDismissProgress * 0.85f).coerceIn(0.15f, 1f)
    val chromeVisible = state.showChrome && dragDismissProgress < 0.04f
    val activeLocale = resources.configuration.locales.let { locales ->
        if (!locales.isEmpty) locales[0] else Locale.getDefault()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backdropAlpha)),
    ) {
        if (state.items.isNotEmpty()) {
            val pagerState = rememberPagerState(
                initialPage = state.currentIndex.coerceIn(0, state.items.lastIndex),
                pageCount = { state.items.size },
            )

            LaunchedEffect(pagerState) {
                snapshotFlow { pagerState.settledPage }.collect { settled ->
                    viewModel.onIntent(MediaViewerIntent.PageChanged(settled))
                }
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { page -> state.items[page].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = state.items[page]
                val isCurrent = page == pagerState.currentPage
                ZoomableMediaPage(
                    media = item,
                    isActivePage = isCurrent,
                    isMuted = state.isMuted,
                    autoPlayVideo = state.autoPlayVideo,
                    showChrome = chromeVisible,
                    onToggleChrome = { viewModel.onIntent(MediaViewerIntent.ToggleChrome) },
                    onToggleMute = { viewModel.onIntent(MediaViewerIntent.ToggleMute) },
                    onDragDismissProgress = { progress ->
                        if (isCurrent) {
                            dragDismissProgress = progress
                        }
                    },
                    onDismiss = onNavigateBack,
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
                )
            }
        }

        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            val current = state.currentMedia
            QingDarkOverlayTheme {
                ViewerTopOverlayBar(
                    dateText = current?.let {
                        ExifFormatter.formatCompactDateTime(
                            epochMillis = it.effectiveDateMillis,
                            locale = activeLocale,
                        )
                    }.orEmpty(),
                    isMotionPhoto = state.isCurrentMotionPhoto,
                    isMotionPlaying = state.isMotionPlaying,
                    isImage = current?.mediaType == MediaType.IMAGE,
                    onBackClick = onNavigateBack,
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
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 18.dp),
        ) {
            val current = state.currentMedia
            if (current != null) {
                QingDarkOverlayTheme {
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
                                            snackbarHostState.showSnackbar(
                                                resources.getString(R.string.wallpaper_set_success),
                                            )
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

    if (state.showManageMediaGuideDialog) {
        ManageMediaPromptDialog(
            onEnableClick = { viewModel.onIntent(MediaViewerIntent.ManageMediaGuideEnableClicked) },
            onContinueSystemClick = {
                viewModel.onIntent(MediaViewerIntent.ManageMediaGuideContinueSystemClicked)
            },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.DismissManageMediaGuideDialog) },
        )
    }
}
