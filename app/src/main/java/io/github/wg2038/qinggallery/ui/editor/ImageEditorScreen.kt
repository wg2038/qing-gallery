@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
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
        modifier = modifier,
    ) {
        Surface(
            shape = QingShapeTokens.Pill,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shadowElevation = 1.dp,
            tonalElevation = 0.dp,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (showUndoRedo) {
                    IconButton(enabled = undoEnabled, onClick = onUndo) {
                        Icon(QingIcons.Undo, contentDescription = stringResource(R.string.editor_undo))
                    }
                    IconButton(enabled = redoEnabled, onClick = onRedo) {
                        Icon(QingIcons.Redo, contentDescription = stringResource(R.string.editor_redo))
                    }
                }
                IconButton(onClick = onReset) {
                    Icon(QingIcons.Restart, contentDescription = stringResource(R.string.editor_reset))
                }
            }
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
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showExitConfirm by remember { mutableStateOf(false) }
    val requestExit: () -> Unit = {
        if (state.hasAnyEdits) showExitConfirm = true else onNavigateBack()
    }

    // System back and the toolbar arrow share the same gate so an edit is never dropped silently.
    BackHandler(enabled = !state.showMediaPicker) { requestExit() }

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
                        undoEnabled = state.strokes.isNotEmpty(),
                        redoEnabled = state.redoStrokes.isNotEmpty(),
                        onUndo = { viewModel.onIntent(ImageEditorIntent.UndoStroke) },
                        onRedo = { viewModel.onIntent(ImageEditorIntent.RedoStroke) },
                        onReset = { viewModel.onIntent(ImageEditorIntent.ResetAllEdits) },
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(onClick = requestExit) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    Button(
                        enabled = !state.isLoading && !state.isSaving && state.selectedMedia != null,
                        onClick = { viewModel.onIntent(ImageEditorIntent.SaveCopyClicked) },
                        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                        modifier = Modifier.padding(end = 8.dp),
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
                val panelAlpha by animateFloatAsState(
                    targetValue = if (state.isLoading) 0.45f else 1f,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "editor_panel_alpha",
                )
                ImageEditorControlsPanel(
                    state = state,
                    onIntent = viewModel::onIntent,
                    modifier = Modifier
                        .alpha(panelAlpha)
                        .then(if (state.isLoading) Modifier.editorInputBlocker() else Modifier),
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isLoading -> {
                    // The editor decode takes a beat, so paint the already cached thumbnail (or the
                    // content uri handed in by the caller) instead of a spinner on an empty surface.
                    val preview = state.selectedMedia?.contentUri ?: initialPreviewUri
                    if (preview != null) {
                        AsyncImage(
                            model = preview.toUri(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp),
                        )
                    }
                }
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
                        modifier = Modifier.padding(14.dp),
                    )

                    if (state.hasAnyEdits) {
                        Surface(
                            shape = QingShapeTokens.Pill,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                            color = if (state.isComparingOriginal) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f)
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(18.dp)
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            viewModel.onIntent(ImageEditorIntent.SetComparingOriginal(true))
                                            tryAwaitRelease()
                                            viewModel.onIntent(ImageEditorIntent.SetComparingOriginal(false))
                                        },
                                    )
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(QingIcons.Compare, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    text = stringResource(
                                        if (state.isComparingOriginal) R.string.editor_original_badge else R.string.editor_hold_compare,
                                    ),
                                    style = MaterialTheme.typography.labelMedium.emphasized(),
                                )
                            }
                        }
                    }
                }
            }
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
