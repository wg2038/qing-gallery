package io.github.wg2038.qinggallery.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.scale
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
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private var pickerObserverJob: Job? = null
    private var nextStrokeId = 1L

    init {
        if (initialMediaId > 0L) {
            loadInitialImageById(initialMediaId)
        } else {
            ensureAvailableImagesObserved()
        }
    }

    private fun loadInitialImageById(mediaId: Long) {
        viewModelScope.launch {
            val target = mediaRepository.getMediaByIds(listOf(mediaId))
                .firstOrNull { !it.isTrashed && it.mediaType == MediaType.IMAGE }
            if (target != null) {
                loadImage(target)
            } else {
                setState { copy(isLoading = false, showMediaPicker = true) }
                ensureAvailableImagesObserved()
            }
        }
    }

    private fun ensureAvailableImagesObserved() {
        if (pickerObserverJob != null) return
        pickerObserverJob = mediaRepository.observeMediaByType(MediaType.IMAGE)
            .flowOn(dispatchers.default)
            .onEach { images ->
                setState { copy(availableImages = images) }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: ImageEditorIntent) {
        when (intent) {
            is ImageEditorIntent.PickImage -> {
                setState { copy(showMediaPicker = false) }
                loadImage(intent.media)
            }
            ImageEditorIntent.OpenMediaPicker -> {
                ensureAvailableImagesObserved()
                setState { copy(showMediaPicker = true) }
            }
            ImageEditorIntent.DismissMediaPicker -> setState { copy(showMediaPicker = false) }
            is ImageEditorIntent.SelectTab -> {
                setState { copy(activeTab = intent.tab) }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SetComparingOriginal -> {
                setState { copy(isComparingOriginal = intent.active) }
            }
            ImageEditorIntent.Rotate90Clockwise -> {
                val curAspect = currentState.currentStageAspect
                setState {
                    copy(transform = transform.rotated90Clockwise(curAspect))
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
                val imgAspect = currentState.currentStageAspect
                setState {
                    copy(transform = transform.withCropPreset(intent.preset, imgAspect))
                }
            }
            ImageEditorIntent.SwapCropAspect -> {
                val imgAspect = currentState.currentStageAspect
                setState {
                    copy(transform = transform.withSwappedAspect(imgAspect))
                }
            }
            is ImageEditorIntent.DragCropHandle -> {
                val imgAspect = currentState.currentStageAspect
                setState {
                    val nextRect = transform.cropRect.adjustedBy(
                        handle = intent.handle,
                        dxFraction = intent.dxFraction,
                        dyFraction = intent.dyFraction,
                        lockedAspect = transform.cropPreset.resolveRatio(
                            imageAspect = imgAspect,
                            originalSwapped = transform.isOriginalAspectSwapped,
                        ),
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
        val previous = currentState
        val previousPreviewJob = previewRenderJob
        previousPreviewJob?.cancel()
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
                previewBmp.scale(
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
            releaseReplacedPreviewBitmaps(
                previous = previous,
                current = currentState,
                pendingPreviewJob = previousPreviewJob,
            )
        }
    }

    /**
     * Releases bitmaps replaced by a new image. The old full-resolution source is only recycled
     * after a still-running preview render (which reads it on a worker) completes; derived thumb
     * and stage bitmaps are no longer referenced by any render job and can go right away.
     */
    private fun releaseReplacedPreviewBitmaps(
        previous: ImageEditorUiState,
        current: ImageEditorUiState,
        pendingPreviewJob: Job?,
    ) {
        val live = listOfNotNull(
            current.originalBitmap,
            current.stageBitmap,
            current.filterThumbBitmap,
        )
        fun isLive(bitmap: Bitmap): Boolean = live.any { it === bitmap }

        val oldOriginal = previous.originalBitmap
        if (oldOriginal != null && !isLive(oldOriginal)) {
            if (pendingPreviewJob != null && !pendingPreviewJob.isCompleted) {
                pendingPreviewJob.invokeOnCompletion {
                    if (!oldOriginal.isRecycled) oldOriginal.recycle()
                }
            } else if (!oldOriginal.isRecycled) {
                oldOriginal.recycle()
            }
        }
        listOf(previous.stageBitmap, previous.filterThumbBitmap).forEach { bitmap ->
            if (bitmap != null && bitmap !== oldOriginal && !isLive(bitmap) && !bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun rebuildStagePreview() {
        val orig = currentState.originalBitmap ?: return
        val snapshot = currentState
        previewRenderJob?.cancel()
        val applyCrop = snapshot.activeTab != EditorTab.CROP
        val hasStageMutations = snapshot.transform.rotationQuarterTurns % 4 != 0 ||
            snapshot.transform.flipHorizontal ||
            kotlin.math.abs(snapshot.transform.straightenDegrees) > 0.1f ||
            (applyCrop && (
                !snapshot.transform.cropRect.isFullFrame ||
                    snapshot.adjustments.sharpness > 0.02f ||
                    snapshot.strokes.isNotEmpty()
                ))
        if (!hasStageMutations) {
            val previousStage = snapshot.stageBitmap
            setState { copy(stageBitmap = orig) }
            if (previousStage != null && previousStage !== orig && !previousStage.isRecycled) {
                previousStage.recycle()
            }
            return
        }
        previewRenderJob = viewModelScope.launch(dispatchers.default) {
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
            // Bitmap rendering is not cancellable mid-flight, so a superseded job must not publish
            // its stale stage over the newer preview.
            if (!isActive) {
                if (stage !== orig) stage.recycle()
                return@launch
            }
            var supersededStage: Bitmap? = null
            setState {
                supersededStage = stageBitmap.takeIf { it !== orig && it !== stage }
                copy(stageBitmap = stage)
            }
            supersededStage?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    private fun exportEditedCopy() {
        val media = currentState.selectedMedia ?: return
        if (currentState.isSaving) return
        val stateSnapshot = currentState
        setState { copy(isSaving = true) }

        viewModelScope.launch {
            val savedUri = try {
                withContext(dispatchers.io) {
                    val fullResSource = MediaStoreExportHelper.loadOrientedBitmap(
                        context = appContext,
                        uri = media.contentUri.toUri(),
                        maxEdgePx = 3072,
                    ) ?: return@withContext null

                    var rendered: Bitmap? = null
                    try {
                        rendered = ImageEditorRenderer.renderFullEditedBitmap(
                            source = fullResSource,
                            transform = stateSnapshot.transform,
                            adjustments = stateSnapshot.adjustments,
                            preset = stateSnapshot.filterPreset,
                            strokes = stateSnapshot.strokes,
                        )
                        MediaStoreExportHelper.saveBitmapToPictures(
                            context = appContext,
                            bitmap = rendered,
                            filePrefix = "QING_EDIT",
                        )
                    } finally {
                        rendered?.let { if (!it.isRecycled) it.recycle() }
                        if (fullResSource !== rendered && !fullResSource.isRecycled) {
                            fullResSource.recycle()
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Rendering or saving failures (including OutOfMemoryError on very
                // large images, after the finally above released the bitmaps) are a
                // failed save, not a crash.
                null
            }
            setState { copy(isSaving = false) }
            if (savedUri != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(ImageEditorEffect.SavedAndFinished(savedUri.toString()))
            } else {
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
        val state = currentState
        val pendingPreviewJob = previewRenderJob
        previewRenderJob?.cancel()
        pickerObserverJob?.cancel()
        setState {
            copy(
                originalBitmap = null,
                stageBitmap = null,
                filterThumbBitmap = null,
            )
        }
        // A cancelled but still running preview job may be reading the original on a worker; wait
        // for it to finish before recycling. The derived stage/thumb are safe to release now.
        val original = state.originalBitmap
        if (original != null) {
            if (pendingPreviewJob != null && !pendingPreviewJob.isCompleted) {
                pendingPreviewJob.invokeOnCompletion {
                    if (!original.isRecycled) original.recycle()
                }
            } else if (!original.isRecycled) {
                original.recycle()
            }
        }
        listOf(state.stageBitmap, state.filterThumbBitmap).forEach { bitmap ->
            if (bitmap != null && bitmap !== original && !bitmap.isRecycled) bitmap.recycle()
        }
    }
}
