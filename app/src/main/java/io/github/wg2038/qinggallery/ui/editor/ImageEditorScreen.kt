@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.ContentUris
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.component.rememberStageGestureSafePadding
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.data.media.mediaThumbnailCacheKey
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.ui.components.SingleMediaPickerSheet

/**
 * Centred capsule group for undo/redo/reset shared by both editors' titleless
 * top bars. Springs in with a slight overshoot whenever an edit state makes
 * it relevant and collapses away completely when there is nothing to undo.
 */
@Composable
fun EditorTopBarActionGroup(
    visible: Boolean,
    showUndoRedo: Boolean,
    undoEnabled: Boolean,
    redoEnabled: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Reset wipes every adjustment, filter, crop and stroke at once, so it always goes through an
    // M3E confirmation instead of firing on a stray tap next to undo/redo.
    var showResetConfirm by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        ) + scaleIn(
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
            initialScale = 0.8f,
        ),
        exit = fadeOut(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        ) + scaleOut(
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
            targetScale = 0.8f,
        ),
    ) {
        // Every top-bar segment is exactly 44.dp tall: a lone reset is a
        // plain 44.dp circle matching the back button, while undo/redo/reset
        // together share one 44.dp capsule.
        if (showUndoRedo) {
            Surface(
                shape = QingShapeTokens.Pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shadowElevation = 1.dp,
                tonalElevation = 0.dp,
                modifier = Modifier.height(44.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    IconButton(
                        enabled = undoEnabled,
                        onClick = onUndo,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(QingIcons.Undo, contentDescription = stringResource(R.string.editor_undo))
                    }
                    IconButton(
                        enabled = redoEnabled,
                        onClick = onRedo,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(QingIcons.Redo, contentDescription = stringResource(R.string.editor_redo))
                    }
                    IconButton(onClick = { showResetConfirm = true }, modifier = Modifier.size(40.dp)) {
                        Icon(QingIcons.Restart, contentDescription = stringResource(R.string.editor_reset))
                    }
                }
            }
        } else {
            FilledTonalIconButton(
                onClick = { showResetConfirm = true },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(QingIcons.Restart, contentDescription = stringResource(R.string.editor_reset))
            }
        }
    }
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.editor_reset_confirm_title)) },
            text = { Text(stringResource(R.string.editor_reset_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onReset()
                    },
                ) {
                    Text(stringResource(R.string.editor_reset_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    }
}

/** Swallows touches so the dimmed control panel cannot be operated while the decode runs. */
private fun Modifier.editorInputBlocker(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(
    viewModel: ImageEditorViewModel,
    onNavigateBack: () -> Unit,
    onSavedExit: () -> Unit,
    initialPreviewUri: String? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExitConfirm by remember { mutableStateOf(false) }
    val requestExit: () -> Unit = {
        if (!state.isSaving) {
            if (state.hasAnyEdits) showExitConfirm = true else onNavigateBack()
        }
    }

    // Only intercept when saving or holding unsaved edits so clean sessions let NavHost drive
    // the predictive back transition directly onto the viewer underneath.
    BackHandler(enabled = !state.showMediaPicker && (state.isSaving || state.hasAnyEdits)) {
        requestExit()
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ImageEditorEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                is ImageEditorEffect.SavedAndFinished -> onSavedExit()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                windowInsets = WindowInsets.statusBars,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    EditorTopBarActionGroup(
                        visible = state.hasAnyEdits ||
                            state.strokes.isNotEmpty() ||
                            state.redoStrokes.isNotEmpty(),
                        showUndoRedo = state.strokes.isNotEmpty() || state.redoStrokes.isNotEmpty(),
                        undoEnabled = state.strokes.isNotEmpty() && !state.isSaving,
                        redoEnabled = state.redoStrokes.isNotEmpty() && !state.isSaving,
                        onUndo = { if (!state.isSaving) viewModel.onIntent(ImageEditorIntent.UndoStroke) },
                        onRedo = { if (!state.isSaving) viewModel.onIntent(ImageEditorIntent.RedoStroke) },
                        onReset = { if (!state.isSaving) viewModel.onIntent(ImageEditorIntent.ResetAllEdits) },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        enabled = !state.isSaving,
                        onClick = requestExit,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    Button(
                        enabled = !state.isLoading &&
                            !state.isSaving &&
                            state.selectedMedia != null &&
                            state.hasAnyEdits,
                        onClick = { viewModel.onIntent(ImageEditorIntent.SaveCopyClicked) },
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .padding(end = 8.dp),
                    ) {
                        if (state.isSaving) {
                            QingMorphingIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(QingIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_save_copy))
                    }
                },
            )
        },
        bottomBar = {
            // Reserved from the first frame: mounting the panel only after the decode finished used
            // to shrink the canvas and shove the photo upward, which read as a hard jump.
            if (state.selectedMedia != null || initialPreviewUri != null) {
                val controlsBlocked = state.isLoading || state.isSaving
                val panelAlpha by animateFloatAsState(
                    targetValue = if (controlsBlocked) 0.45f else 1f,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "editor_panel_alpha",
                )
                ImageEditorControlsPanel(
                    state = state,
                    onIntent = viewModel::onIntent,
                    modifier = Modifier
                        .alpha(panelAlpha)
                        .then(if (controlsBlocked) Modifier.editorInputBlocker() else Modifier),
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (state.isSaving) Modifier.editorInputBlocker() else Modifier),
        ) {
            val previewMedia = state.selectedMedia
            val preview = previewMedia?.contentUri ?: initialPreviewUri
            val isCanvasReady = !state.isLoading && state.selectedMedia != null && state.stageBitmap != null
            val canvasAlpha by animateFloatAsState(
                targetValue = if (isCanvasReady) 1f else 0f,
                animationSpec = tween(durationMillis = 120),
                label = "image_editor_canvas_reveal",
            )
            // Share identical stage padding between the placeholder preview and the decoded editor
            // canvas so the image bounds never shrink or jump when the canvas fades in.
            val stagePadding = rememberStageGestureSafePadding()

            // Keep the cached preview painted underneath while the editor bitmap decodes and
            // crossfades in, resolving the viewer's full-res Coil MemoryCache key synchronously
            // on frame 1 (even before Room returns selectedMedia) so there is zero blank flash.
            if (preview != null && (!isCanvasReady || canvasAlpha < 0.99f)) {
                val previewMediaId = remember(previewMedia?.id, initialPreviewUri) {
                    previewMedia?.id ?: initialPreviewUri?.let {
                        runCatching { ContentUris.parseId(it.toUri()) }.getOrNull()
                    }
                }
                val placeholderKey = remember(previewMediaId, previewMedia?.dateModifiedSeconds) {
                    val mediaId = previewMediaId ?: return@remember null
                    val memoryCache = SingletonImageLoader.get(context).memoryCache ?: return@remember null
                    val viewerPrefix = "viewer_${mediaId}_"
                    memoryCache.keys.firstOrNull { it.key.startsWith(viewerPrefix) }?.key
                        ?: previewMedia?.let { media ->
                            listOf(320, 360, 240).firstNotNullOfOrNull { targetPx ->
                                val key = mediaThumbnailCacheKey(
                                    mediaId = media.id,
                                    dateModifiedSeconds = media.dateModifiedSeconds,
                                    targetPx = targetPx,
                                    mediaType = MediaType.IMAGE,
                                )
                                key.takeIf { memoryCache[MemoryCache.Key(it)] != null }
                            }
                        }
                        ?: memoryCache.keys.firstOrNull { it.key.contains("_${mediaId}_") }?.key
                }
                val previewRequest = remember(preview, placeholderKey) {
                    ImageRequest.Builder(context)
                        .data(preview.toUri())
                        .size(1440, 1440)
                        .precision(Precision.INEXACT)
                        .crossfade(false)
                        .apply {
                            if (placeholderKey != null) {
                                placeholderMemoryCacheKey(placeholderKey)
                            }
                        }
                        .build()
                }
                AsyncImage(
                    model = previewRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(stagePadding),
                )
            }

            when {
                state.isLoading -> Unit
                state.selectedMedia == null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Text(
                            text = stringResource(R.string.editor_pick_prompt),
                            style = MaterialTheme.typography.titleMedium.emphasized(),
                        )
                        FilledTonalButton(
                            onClick = { viewModel.onIntent(ImageEditorIntent.OpenMediaPicker) },
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        ) {
                            Icon(QingIcons.AddPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.toolbox_choose_photo))
                        }
                    }
                }
                else -> {
                    ImageEditorCanvas(
                        stageBitmap = state.stageBitmap,
                        originalBitmap = state.originalBitmap,
                        isComparingOriginal = state.isComparingOriginal,
                        colorMatrix4x5 = state.colorMatrix4x5,
                        opticalSpec = ImageEditorMath.effectiveOpticalSpec(
                            state.filterPreset,
                            state.filterIntensity,
                        ),
                        activeTab = state.activeTab,
                        cropRect = state.transform.cropRect,
                        markupTool = state.markupTool,
                        markupColorArgb = state.markupColorArgb,
                        markupWidthFraction = state.markupWidthFraction,
                        onCropDrag = { handle, dx, dy ->
                            viewModel.onIntent(ImageEditorIntent.DragCropHandle(handle, dx, dy))
                        },
                        onStrokeCommitted = { pts ->
                            viewModel.onIntent(ImageEditorIntent.CommitStroke(pts))
                        },
                        onCanvasInteraction = {
                            if (state.markupPaletteExpanded) {
                                viewModel.onIntent(ImageEditorIntent.SetMarkupPaletteExpanded(false))
                            }
                        },
                        isCropApplied = state.isCropApplied,
                        comparePillVisible = state.hasAnyEdits,
                        onCompareChanged = { active ->
                            viewModel.onIntent(ImageEditorIntent.SetComparingOriginal(active))
                        },
                        strokes = state.strokes,
                        modifier = Modifier
                            .padding(stagePadding)
                            .graphicsLayer { alpha = canvasAlpha },
                    )
                }
            }

            EditorFilterIntensityPill(
                visible = state.selectedMedia != null &&
                    state.activeTab == EditorTab.FILTER &&
                    state.filterPreset != EditorFilterPreset.ORIGINAL &&
                    !state.isComparingOriginal,
                filterIntensity = state.filterIntensity,
                onIntensityChange = { intensity ->
                    viewModel.onIntent(ImageEditorIntent.SetFilterIntensity(intensity))
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }
    }

    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            title = { Text(stringResource(R.string.editor_exit_title)) },
            text = { Text(stringResource(R.string.editor_exit_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitConfirm = false
                        onNavigateBack()
                    },
                ) {
                    Text(stringResource(R.string.editor_exit_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (state.showMediaPicker) {
        SingleMediaPickerSheet(
            title = stringResource(R.string.toolbox_choose_photo),
            items = state.availableImages,
            onSelect = { viewModel.onIntent(ImageEditorIntent.PickImage(it)) },
            onDismiss = {
                if (state.selectedMedia == null) onNavigateBack()
                else viewModel.onIntent(ImageEditorIntent.DismissMediaPicker)
            },
        )
    }
}
