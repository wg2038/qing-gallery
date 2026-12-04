package io.github.wg2038.qinggallery.ui.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.dispatchers.DefaultDispatcherProvider
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.ExifFormatter
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.ui.collections.AddToAlbumBottomSheet
import io.github.wg2038.qinggallery.ui.navigation.qingSharedMedia
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.vault.PendingVaultMove
import io.github.wg2038.qinggallery.ui.viewer.components.ExifInfoBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.SharePrivacyBottomSheet
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerBottomActionCapsule
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerSystemActions
import io.github.wg2038.qinggallery.ui.viewer.components.ViewerTopOverlayBar
import io.github.wg2038.qinggallery.ui.viewer.components.ZoomableMediaPage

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
    aiRepository: AiRepository? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val view = LocalView.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var dragDismissProgress by remember { mutableFloatStateOf(0f) }
    var pendingWrite by remember { mutableStateOf<PendingViewerWrite?>(null) }
    var pendingVaultMove by remember { mutableStateOf<PendingVaultMove?>(null) }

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

    BackHandler {
        if (state.showExifSheet) {
            viewModel.onIntent(MediaViewerIntent.CloseExifSheet)
        } else {
            onNavigateBack()
        }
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

                is MediaViewerEffect.CopyImageToClipboard -> {
                    val ok = ViewerSystemActions.copyImageToClipboard(
                        context = context,
                        item = effect.item,
                        dispatchers = DefaultDispatcherProvider,
                    )
                    Toast.makeText(
                        context,
                        resources.getString(
                            if (ok) R.string.viewer_image_copied else R.string.viewer_action_failed,
                        ),
                        Toast.LENGTH_SHORT,
                    ).show()
                }

                is MediaViewerEffect.PrintImage -> {
                    val ok = ViewerSystemActions.printImage(
                        context = context,
                        item = effect.item,
                        dispatchers = DefaultDispatcherProvider,
                    )
                    if (!ok) {
                        Toast.makeText(
                            context,
                            resources.getString(R.string.viewer_print_unavailable),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }

                is MediaViewerEffect.LaunchWallpaperChooser -> {
                    runCatching {
                        val attachIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
                            addCategory(Intent.CATEGORY_DEFAULT)
                            setDataAndType(effect.item.contentUri.toUri(), effect.item.mimeType)
                            putExtra("mimeType", effect.item.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(attachIntent, resources.getString(R.string.exif_set_wallpaper)),
                        )
                    }.onFailure {
                        Toast.makeText(context, resources.getString(R.string.exif_wallpaper_unavailable), Toast.LENGTH_SHORT).show()
                    }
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
                    sharedElementModifier = Modifier.qingSharedMedia(
                        mediaId = item.id,
                        enabled = isCurrent,
                    ),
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
            ViewerTopOverlayBar(
                dateText = current?.let { ExifFormatter.formatDateTime(it.effectiveDateMillis) }.orEmpty(),
                counterText = if (state.items.isNotEmpty()) {
                    "${state.currentIndex + 1} / ${state.items.size}"
                } else {
                    ""
                },
                isMotionPhoto = state.isCurrentMotionPhoto,
                isMotionPlaying = state.isMotionPlaying,
                isImage = current?.mediaType == MediaType.IMAGE,
                isCustomAlbumScope = state.isCustomAlbumScope,
                onBackClick = onNavigateBack,
                onToggleMotionPlay = { viewModel.onIntent(MediaViewerIntent.ToggleMotionPlayback) },
                onEditClick = {
                    current?.let { onEditMedia(it.id, it.mediaType) }
                },
                onInfoClick = { viewModel.onIntent(MediaViewerIntent.OpenExifSheet) },
                onCopyImageClick = { viewModel.onIntent(MediaViewerIntent.CopyImageClicked) },
                onPrintClick = { viewModel.onIntent(MediaViewerIntent.PrintImageClicked) },
                onSetWallpaperClick = { viewModel.onIntent(MediaViewerIntent.SetWallpaperClicked) },
                onExportMotionVideoClick = { viewModel.onIntent(MediaViewerIntent.ExportMotionVideoClicked) },
                onExtractStillFrameClick = { viewModel.onIntent(MediaViewerIntent.ExtractStillFrameClicked) },
                onMoveToVaultClick = { viewModel.onIntent(MediaViewerIntent.MoveCurrentToVaultClicked) },
                onRemoveFromAlbumClick = {
                    viewModel.onIntent(MediaViewerIntent.RemoveFromCurrentAlbumClicked)
                },
            )
        }

        AnimatedVisibility(
            visible = chromeVisible && state.currentMedia != null,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
        ) {
            val current = state.currentMedia
            if (current != null) {
                ViewerBottomActionCapsule(
                    isFavorite = current.isFavorite,
                    onShareClick = { viewModel.onIntent(MediaViewerIntent.ShareCurrentClicked) },
                    onFavoriteClick = {
                        viewModel.onIntent(MediaViewerIntent.ToggleFavoriteCurrentClicked)
                    },
                    onAddToAlbumClick = {
                        viewModel.onIntent(MediaViewerIntent.OpenAddToAlbumSheet)
                    },
                    onInfoClick = { viewModel.onIntent(MediaViewerIntent.OpenExifSheet) },
                    onTrashClick = { viewModel.onIntent(MediaViewerIntent.TrashCurrentClicked) },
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

    if (state.showAddToAlbumSheet) {
        AddToAlbumBottomSheet(
            albums = state.customAlbums,
            onSelectAlbum = { album ->
                viewModel.onIntent(MediaViewerIntent.AddCurrentToAlbum(album.id))
            },
            onCreateNewAlbum = { name ->
                viewModel.onIntent(MediaViewerIntent.CreateAlbumAndAddCurrent(name))
            },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.CloseAddToAlbumSheet) },
        )
    }

    if (state.showExifSheet) {
        ExifInfoBottomSheet(
            metadata = state.currentExif,
            isLoading = state.isLoadingExif,
            isImage = state.currentMedia?.mediaType == MediaType.IMAGE,
            onCopySummary = { meta ->
                viewModel.onIntent(MediaViewerIntent.CopyExifSummaryClicked(meta))
            },
            onCopyPath = { text ->
                viewModel.onIntent(MediaViewerIntent.CopyTextClicked(text))
            },
            onShareClick = {
                viewModel.onIntent(MediaViewerIntent.CloseExifSheet)
                viewModel.onIntent(MediaViewerIntent.ShareCurrentClicked)
            },
            onSetWallpaperClick = {
                viewModel.onIntent(MediaViewerIntent.CloseExifSheet)
                viewModel.onIntent(MediaViewerIntent.SetWallpaperClicked)
            },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.CloseExifSheet) },
            currentMedia = state.currentMedia,
            aiRepository = aiRepository,
        )
    }

    if (state.showPinSetupForVault) {
        PinSetupDialog(
            isChangingExisting = false,
            onPinConfirmed = { pin -> viewModel.onIntent(MediaViewerIntent.PinConfiguredForVault(pin)) },
            onDismiss = { viewModel.onIntent(MediaViewerIntent.DismissVaultPinSetup) },
        )
    }
}
