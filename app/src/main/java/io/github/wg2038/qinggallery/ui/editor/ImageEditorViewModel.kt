package io.github.wg2038.qinggallery.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.ImageEditorRenderer
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

class ImageEditorViewModel(
    private val initialMediaId: Long,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<ImageEditorUiState, ImageEditorIntent, ImageEditorEffect>(
    ImageEditorUiState(
        showMediaPicker = initialMediaId <= 0L,
        isLoading = initialMediaId > 0L,
        colorMatrix4x5 = ImageEditorMath.buildCombinedColorMatrix4x5(
            EditorAdjustments(),
            EditorFilterPreset.ORIGINAL,
        ),
    ),
) {
    private var previewRenderJob: Job? = null
    private var nextStrokeId = 1L
    private var initialLoaded = false

    init {
        mediaRepository.observeAllIndexedMedia()
            .onEach { allMedia ->
                val images = allMedia.filter { !it.isTrashed && it.mediaType == MediaType.IMAGE }
                setState { copy(availableImages = images) }
                if (!initialLoaded && initialMediaId > 0L) {
                    val target = images.firstOrNull { it.id == initialMediaId }
                    if (target != null) {
                        initialLoaded = true
                        loadImage(target)
                    } else if (images.isNotEmpty()) {
                        initialLoaded = true
                        setState { copy(isLoading = false, showMediaPicker = true) }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: ImageEditorIntent) {
        when (intent) {
            is ImageEditorIntent.PickImage -> {
                setState { copy(showMediaPicker = false) }
                loadImage(intent.media)
            }
            ImageEditorIntent.OpenMediaPicker -> setState { copy(showMediaPicker = true) }
            ImageEditorIntent.DismissMediaPicker -> setState { copy(showMediaPicker = false) }
            is ImageEditorIntent.SelectTab -> {
                setState { copy(activeTab = intent.tab) }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SetComparingOriginal -> {
                setState { copy(isComparingOriginal = intent.active) }
            }
            ImageEditorIntent.Rotate90Clockwise -> {
                setState {
                    val nextTurns = (transform.rotationQuarterTurns + 1) % 4
                    copy(
                        transform = transform.copy(
                            rotationQuarterTurns = nextTurns,
                            cropRect = NormalizedCropRect(),
                            cropPreset = CropAspectPreset.FREE,
                        ),
                    )
                }
                rebuildStagePreview()
            }
            ImageEditorIntent.ToggleFlipHorizontal -> {
                setState {
                    copy(transform = transform.copy(flipHorizontal = !transform.flipHorizontal))
                }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SetStraighten -> {
                setState {
                    copy(transform = transform.copy(straightenDegrees = intent.degrees.coerceIn(-45f, 45f)))
                }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SelectCropPreset -> {
                val stage = currentState.stageBitmap ?: currentState.originalBitmap
                val imgAspect = if (stage != null && stage.height > 0) {
                    stage.width.toFloat() / stage.height.toFloat()
                } else {
                    1f
                }
                val fitted = NormalizedCropRect.fitAspect(intent.preset.ratio, imgAspect)
                setState {
                    copy(transform = transform.copy(cropPreset = intent.preset, cropRect = fitted))
                }
            }
            is ImageEditorIntent.DragCropHandle -> {
                val stage = currentState.stageBitmap ?: currentState.originalBitmap
                val imgAspect = if (stage != null && stage.height > 0) {
                    stage.width.toFloat() / stage.height.toFloat()
                } else {
                    1f
                }
                setState {
                    val nextRect = transform.cropRect.adjustedBy(
                        handle = intent.handle,
                        dxFraction = intent.dxFraction,
                        dyFraction = intent.dyFraction,
                        lockedAspect = transform.cropPreset.ratio,
                        imageAspect = imgAspect,
                    )
                    copy(transform = transform.copy(cropRect = nextRect))
                }
            }
            is ImageEditorIntent.SelectAdjustKind -> setState { copy(activeAdjustKind = intent.kind) }
            is ImageEditorIntent.UpdateAdjustmentValue -> {
                val updated = applyAdjustValue(currentState.adjustments, intent.kind, intent.value)
                val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(updated, currentState.filterPreset)
                setState { copy(adjustments = updated, colorMatrix4x5 = matrix) }
                if (intent.kind == AdjustSliderKind.SHARPNESS) {
                    rebuildStagePreview()
                }
            }
            is ImageEditorIntent.SelectFilterPreset -> {
                val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(currentState.adjustments, intent.preset)
                setState { copy(filterPreset = intent.preset, colorMatrix4x5 = matrix) }
            }
            is ImageEditorIntent.SelectMarkupTool -> setState { copy(markupTool = intent.tool) }
            is ImageEditorIntent.SelectMarkupColor -> setState { copy(markupColorArgb = intent.argb) }
            is ImageEditorIntent.SetMarkupWidth -> {
                setState { copy(markupWidthFraction = intent.widthFraction.coerceIn(0.006f, 0.045f)) }
            }
            is ImageEditorIntent.CommitStroke -> {
                if (intent.points.size < 2) return
                val newStroke = MarkupStroke(
                    id = nextStrokeId++,
                    tool = currentState.markupTool,
                    colorArgb = currentState.markupColorArgb,
                    widthFraction = currentState.markupWidthFraction,
                    points = intent.points,
                )
                setState { copy(strokes = strokes + newStroke, redoStrokes = emptyList()) }
                rebuildStagePreview()
            }
            ImageEditorIntent.UndoStroke -> {
                val list = currentState.strokes
                if (list.isEmpty()) return
                setState {
                    copy(
                        strokes = list.dropLast(1),
                        redoStrokes = listOf(list.last()) + redoStrokes,
                    )
                }
                rebuildStagePreview()
            }
            ImageEditorIntent.RedoStroke -> {
                val redo = currentState.redoStrokes
                if (redo.isEmpty()) return
                setState {
                    copy(
                        strokes = strokes + redo.first(),
                        redoStrokes = redo.drop(1),
                    )
                }
                rebuildStagePreview()
            }
            ImageEditorIntent.ResetAllEdits -> {
                val defaultMatrix = ImageEditorMath.buildCombinedColorMatrix4x5(
                    EditorAdjustments(),
                    EditorFilterPreset.ORIGINAL,
                )
                setState {
                    copy(
                        transform = EditorTransformState(),
                        adjustments = EditorAdjustments(),
                        filterPreset = EditorFilterPreset.ORIGINAL,
                        strokes = emptyList(),
                        redoStrokes = emptyList(),
                        colorMatrix4x5 = defaultMatrix,
                    )
                }
                rebuildStagePreview()
            }
            ImageEditorIntent.SaveCopyClicked -> exportEditedCopy()
        }
    }

    private fun loadImage(media: MediaItem) {
        setState {
            copy(
                selectedMedia = media,
                isLoading = true,
                transform = EditorTransformState(),
                adjustments = EditorAdjustments(),
                filterPreset = EditorFilterPreset.ORIGINAL,
                strokes = emptyList(),
                redoStrokes = emptyList(),
                colorMatrix4x5 = ImageEditorMath.buildCombinedColorMatrix4x5(
                    EditorAdjustments(),
                    EditorFilterPreset.ORIGINAL,
                ),
            )
        }
        viewModelScope.launch {
            val previewBmp = MediaStoreExportHelper.loadOrientedBitmap(
                context = appContext,
                uri = media.contentUri.toUri(),
                maxEdgePx = 1440,
            )
            if (previewBmp == null) {
                setState { copy(isLoading = false) }
                sendEffect(ImageEditorEffect.ShowMessage(R.string.editor_load_failed))
                return@launch
            }
            val thumb = withContext(dispatchers.default) {
                val ratio = min(140f / previewBmp.width, 140f / previewBmp.height).coerceAtMost(1f)
                Bitmap.createScaledBitmap(
                    previewBmp,
                    (previewBmp.width * ratio).toInt().coerceAtLeast(32),
                    (previewBmp.height * ratio).toInt().coerceAtLeast(32),
                    true,
                )
            }
            setState {
                copy(
                    isLoading = false,
                    originalBitmap = previewBmp,
                    stageBitmap = previewBmp,
                    filterThumbBitmap = thumb,
                )
            }
            rebuildStagePreview()
        }
    }

    private fun rebuildStagePreview() {
        val orig = currentState.originalBitmap ?: return
        val snapshot = currentState
        previewRenderJob?.cancel()
        previewRenderJob = viewModelScope.launch(dispatchers.default) {
            val applyCrop = snapshot.activeTab != EditorTab.CROP
            val stage = ImageEditorRenderer.buildTransformedStageBitmap(
                source = orig,
                transform = snapshot.transform,
                applyCrop = applyCrop,
            )
            if (snapshot.adjustments.sharpness > 0.02f && applyCrop) {
                ImageEditorRenderer.applyUnsharpMaskInPlace(stage, snapshot.adjustments.sharpness)
            }
            if (snapshot.strokes.isNotEmpty() && applyCrop) {
                ImageEditorRenderer.drawMarkupStrokes(Canvas(stage), stage, snapshot.strokes)
            }
            setState { copy(stageBitmap = stage) }
        }
    }

    private fun exportEditedCopy() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isSaving) return
        val stateSnapshot = currentState
        setState { copy(isSaving = true) }

        viewModelScope.launch {
            val savedUri = withContext(dispatchers.io) {
                val fullResSource = MediaStoreExportHelper.loadOrientedBitmap(
                    context = appContext,
                    uri = media.contentUri.toUri(),
                    maxEdgePx = 3072,
                ) ?: return@withContext null

                val rendered = ImageEditorRenderer.renderFullEditedBitmap(
                    source = fullResSource,
                    transform = stateSnapshot.transform,
                    adjustments = stateSnapshot.adjustments,
                    preset = stateSnapshot.filterPreset,
                    strokes = stateSnapshot.strokes,
                )
                if (fullResSource !== rendered) fullResSource.recycle()
                val inserted = MediaStoreExportHelper.saveBitmapToPictures(
                    context = appContext,
                    bitmap = rendered,
                    filePrefix = "QING_EDIT",
                )
                rendered.recycle()
                inserted
            }
            if (savedUri != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                setState { copy(isSaving = false) }
                sendEffect(ImageEditorEffect.SavedAndFinished(savedUri.toString()))
            } else {
                setState { copy(isSaving = false) }
                sendEffect(ImageEditorEffect.ShowMessage(R.string.editor_save_failed))
            }
        }
    }

    private fun applyAdjustValue(
        base: EditorAdjustments,
        kind: AdjustSliderKind,
        value: Float,
    ): EditorAdjustments = when (kind) {
        AdjustSliderKind.BRIGHTNESS -> base.copy(brightness = value)
        AdjustSliderKind.CONTRAST -> base.copy(contrast = value)
        AdjustSliderKind.SATURATION -> base.copy(saturation = value)
        AdjustSliderKind.HIGHLIGHTS -> base.copy(highlights = value)
        AdjustSliderKind.SHADOWS -> base.copy(shadows = value)
        AdjustSliderKind.WARMTH -> base.copy(warmth = value)
        AdjustSliderKind.SHARPNESS -> base.copy(sharpness = value)
    }

    override fun onCleared() {
        super.onCleared()
        previewRenderJob?.cancel()
    }
}
