package io.github.wg2038.qinggallery.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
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
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import io.github.wg2038.qinggallery.domain.usecase.NormalizedCropRect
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
    private var loadImageJob: Job? = null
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
                // Rotation reseeds the crop rect, so a previously applied crop no longer describes
                // the stage: fall back to adjusting and let the rebuild show the new draft.
                setState {
                    val oldCrop = transform.cropRect
                    val nextTransform = transform.rotated90Clockwise(curAspect)
                    val nextCrop = nextTransform.cropRect
                    fun remap(list: List<MarkupStroke>): List<MarkupStroke> {
                        if (list.isEmpty()) return list
                        val uncropped = if (oldCrop.isFullFrame) {
                            list
                        } else {
                            ImageEditorMath.remapStrokesForCropChange(list, oldCrop, NormalizedCropRect())
                        }
                        val rotated = ImageEditorMath.remapStrokesRotate90Clockwise(uncropped)
                        return if (nextCrop.isFullFrame) {
                            rotated
                        } else {
                            ImageEditorMath.remapStrokesForCropChange(rotated, NormalizedCropRect(), nextCrop)
                        }
                    }
                    copy(
                        transform = nextTransform,
                        isCropApplied = false,
                        strokes = remap(strokes),
                        redoStrokes = remap(redoStrokes),
                    )
                }
                rebuildStagePreview()
            }
            ImageEditorIntent.ToggleFlipHorizontal -> {
                setState {
                    copy(
                        transform = transform.toggledFlipHorizontal(),
                        strokes = ImageEditorMath.remapStrokesFlipHorizontal(strokes),
                        redoStrokes = ImageEditorMath.remapStrokesFlipHorizontal(redoStrokes),
                    )
                }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SetStraighten -> {
                val stageAspect = currentState.currentStageAspect
                val clamped = intent.degrees.coerceIn(-45f, 45f)
                setState {
                    val oldDegrees = transform.straightenDegrees
                    val nextStrokes = if (strokes.isNotEmpty() && oldDegrees != clamped) {
                        ImageEditorMath.remapStrokesForStraightenChange(
                            strokes = strokes,
                            oldDegrees = oldDegrees,
                            newDegrees = clamped,
                            stageAspect = stageAspect,
                            cropRect = transform.cropRect,
                        )
                    } else {
                        strokes
                    }
                    val nextRedo = if (redoStrokes.isNotEmpty() && oldDegrees != clamped) {
                        ImageEditorMath.remapStrokesForStraightenChange(
                            strokes = redoStrokes,
                            oldDegrees = oldDegrees,
                            newDegrees = clamped,
                            stageAspect = stageAspect,
                            cropRect = transform.cropRect,
                        )
                    } else {
                        redoStrokes
                    }
                    copy(
                        transform = transform.copy(straightenDegrees = clamped),
                        strokes = nextStrokes,
                        redoStrokes = nextRedo,
                    )
                }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SelectCropPreset -> {
                val imgAspect = currentState.currentStageAspect
                val wasCropApplied = currentState.isCropApplied
                setState {
                    val oldCrop = transform.cropRect
                    val nextTransform = transform.withCropPreset(intent.preset, imgAspect)
                    val newCrop = nextTransform.cropRect
                    copy(
                        transform = nextTransform,
                        isCropApplied = false,
                        strokes = ImageEditorMath.remapStrokesForCropChange(strokes, oldCrop, newCrop),
                        redoStrokes = ImageEditorMath.remapStrokesForCropChange(redoStrokes, oldCrop, newCrop),
                    )
                }
                // A preset change is a new draft: if the cropped stage was being previewed it must
                // revert to the uncropped stage with the new overlay rect.
                if (wasCropApplied) rebuildStagePreview()
            }
            ImageEditorIntent.SwapCropAspect -> {
                val imgAspect = currentState.currentStageAspect
                val wasCropApplied = currentState.isCropApplied
                setState {
                    val oldCrop = transform.cropRect
                    val nextTransform = transform.withSwappedAspect(imgAspect)
                    val newCrop = nextTransform.cropRect
                    copy(
                        transform = nextTransform,
                        isCropApplied = false,
                        strokes = ImageEditorMath.remapStrokesForCropChange(strokes, oldCrop, newCrop),
                        redoStrokes = ImageEditorMath.remapStrokesForCropChange(redoStrokes, oldCrop, newCrop),
                    )
                }
                if (wasCropApplied) rebuildStagePreview()
            }
            is ImageEditorIntent.DragCropHandle -> {
                val imgAspect = currentState.currentStageAspect
                val wasCropApplied = currentState.isCropApplied
                setState {
                    val oldCrop = transform.cropRect
                    val nextRect = oldCrop.adjustedBy(
                        handle = intent.handle,
                        dxFraction = intent.dxFraction,
                        dyFraction = intent.dyFraction,
                        lockedAspect = transform.cropPreset.resolveRatio(
                            imageAspect = imgAspect,
                            originalSwapped = transform.isOriginalAspectSwapped,
                        ),
                        imageAspect = imgAspect,
                    )
                    copy(
                        transform = transform.copy(cropRect = nextRect),
                        isCropApplied = false,
                        strokes = ImageEditorMath.remapStrokesForCropChange(strokes, oldCrop, nextRect),
                        redoStrokes = ImageEditorMath.remapStrokesForCropChange(redoStrokes, oldCrop, nextRect),
                    )
                }
                // Dragging is only reachable from the adjusting overlay, so this is defensive:
                // if a drag ever lands while the applied preview is up, revert the stage once.
                if (wasCropApplied) rebuildStagePreview()
            }
            ImageEditorIntent.ToggleCropApplied -> {
                setState { copy(isCropApplied = !isCropApplied) }
                rebuildStagePreview()
            }
            is ImageEditorIntent.SelectAdjustKind -> setState { copy(activeAdjustKind = intent.kind) }
            is ImageEditorIntent.UpdateAdjustmentValue -> {
                val updated = applyAdjustValue(currentState.adjustments, intent.kind, intent.value)
                val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(
                    updated,
                    currentState.filterPreset,
                    currentState.filterIntensity,
                )
                setState { copy(adjustments = updated, colorMatrix4x5 = matrix) }
                if (intent.kind == AdjustSliderKind.SHARPNESS) {
                    rebuildStagePreview()
                }
            }
            is ImageEditorIntent.SelectFilterPreset -> {
                val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(
                    currentState.adjustments,
                    intent.preset,
                    currentState.filterIntensity,
                )
                setState { copy(filterPreset = intent.preset, colorMatrix4x5 = matrix) }
            }
            is ImageEditorIntent.SetFilterIntensity -> {
                val intensity = intent.intensity.coerceIn(0f, 1f)
                val matrix = ImageEditorMath.buildCombinedColorMatrix4x5(
                    currentState.adjustments,
                    currentState.filterPreset,
                    intensity,
                )
                setState { copy(filterIntensity = intensity, colorMatrix4x5 = matrix) }
            }
            is ImageEditorIntent.SelectMarkupTool -> setState {
                copy(
                    markupTool = intent.tool,
                    // The mosaic tool has no colour, so its palette never floats.
                    markupPaletteExpanded = markupPaletteExpanded &&
                        intent.tool != MarkupTool.MOSAIC_BLUR,
                )
            }
            is ImageEditorIntent.SelectMarkupColor -> setState {
                copy(markupColorArgb = intent.argb, markupPaletteExpanded = false)
            }
            is ImageEditorIntent.SetMarkupPaletteExpanded -> {
                setState { copy(markupPaletteExpanded = intent.expanded) }
            }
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
                if (newStroke.tool == MarkupTool.MOSAIC_BLUR) {
                    rebuildStagePreview()
                }
            }
            ImageEditorIntent.UndoStroke -> {
                val list = currentState.strokes
                if (list.isEmpty()) return
                val removed = list.last()
                setState {
                    copy(
                        strokes = list.dropLast(1),
                        redoStrokes = listOf(removed) + redoStrokes,
                    )
                }
                if (removed.tool == MarkupTool.MOSAIC_BLUR) {
                    rebuildStagePreview()
                }
            }
            ImageEditorIntent.RedoStroke -> {
                val redo = currentState.redoStrokes
                if (redo.isEmpty()) return
                val restored = redo.first()
                setState {
                    copy(
                        strokes = strokes + restored,
                        redoStrokes = redo.drop(1),
                    )
                }
                if (restored.tool == MarkupTool.MOSAIC_BLUR) {
                    rebuildStagePreview()
                }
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
                        filterIntensity = 1f,
                        markupPaletteExpanded = false,
                        isCropApplied = false,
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
        // Cancel any in-flight load so a slow previous image cannot publish its
        // bitmaps over the newly selected one.
        loadImageJob?.cancel()
        previewRenderJob?.cancel()
        setState {
            copy(
                selectedMedia = media,
                isLoading = true,
                originalBitmap = null,
                stageBitmap = null,
                filterThumbBitmap = null,
                transform = EditorTransformState(),
                adjustments = EditorAdjustments(),
                filterPreset = EditorFilterPreset.ORIGINAL,
                filterIntensity = 1f,
                markupPaletteExpanded = false,
                isCropApplied = false,
                strokes = emptyList(),
                redoStrokes = emptyList(),
                colorMatrix4x5 = ImageEditorMath.buildCombinedColorMatrix4x5(
                    EditorAdjustments(),
                    EditorFilterPreset.ORIGINAL,
                ),
            )
        }
        loadImageJob = viewModelScope.launch {
            val previewBmp = try {
                MediaStoreExportHelper.loadOrientedBitmap(
                    context = appContext,
                    uri = media.contentUri.toUri(),
                    maxEdgePx = 1440,
                )
            } catch (_: OutOfMemoryError) {
                null
            }
            if (previewBmp == null) {
                setState { copy(isLoading = false, selectedMedia = null) }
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
            if (!isActive) return@launch
            setState {
                copy(
                    isLoading = false,
                    originalBitmap = previewBmp,
                    stageBitmap = previewBmp,
                    filterThumbBitmap = thumb,
                )
            }
        }
    }

    private fun rebuildStagePreview() {
        val orig = currentState.originalBitmap ?: return
        val snapshot = currentState
        previewRenderJob?.cancel()
        // Leaving the crop tab still previews the crop implicitly; an explicit Apply inside the
        // tab previews it too, until the user toggles back to adjusting.
        val applyCrop = snapshot.activeTab != EditorTab.CROP || snapshot.isCropApplied
        // Only mosaic strokes need to be baked onto the pixel stage; non-mosaic
        // markup strokes render in an unfiltered overlay layer after the color/optical
        // filter pass in ImageEditorCanvas so their colors match export exactly.
        val mosaicStrokes = snapshot.strokes.filter { it.tool == MarkupTool.MOSAIC_BLUR }
        val hasStageMutations = snapshot.transform.rotationQuarterTurns % 4 != 0 ||
            snapshot.transform.flipHorizontal ||
            kotlin.math.abs(snapshot.transform.straightenDegrees) > 0.1f ||
            (applyCrop && (
                !snapshot.transform.cropRect.isFullFrame ||
                    snapshot.adjustments.sharpness > 0.02f ||
                    mosaicStrokes.isNotEmpty()
                ))
        if (!hasStageMutations) {
            setState { copy(stageBitmap = orig) }
            return
        }
        previewRenderJob = viewModelScope.launch(dispatchers.default) {
            val stage = ImageEditorRenderer.buildTransformedStageBitmap(
                source = orig,
                transform = snapshot.transform,
                applyCrop = applyCrop,
            )
            var published = false
            try {
                if (snapshot.adjustments.sharpness > 0.02f && applyCrop) {
                    ImageEditorRenderer.applyUnsharpMaskInPlace(stage, snapshot.adjustments.sharpness)
                }
                if (mosaicStrokes.isNotEmpty() && applyCrop) {
                    ImageEditorRenderer.drawMarkupStrokes(Canvas(stage), stage, mosaicStrokes)
                }
                // Bitmap rendering is not cancellable mid-flight, so a superseded job must not publish
                // its stale stage over the newer preview.
                if (!isActive) {
                    return@launch
                }
                setState { copy(stageBitmap = stage) }
                published = true
            } finally {
                if (!published && stage !== orig && !stage.isRecycled) {
                    stage.recycle()
                }
            }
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
                    exportEditedBitmapWithOomFallback(
                        loadSource = { maxEdgePx ->
                            MediaStoreExportHelper.loadOrientedBitmap(
                                context = appContext,
                                uri = media.contentUri.toUri(),
                                maxEdgePx = maxEdgePx,
                            )
                        },
                        renderAndSave = { fullResSource ->
                            var rendered: Bitmap? = null
                            try {
                                rendered = ImageEditorRenderer.renderFullEditedBitmap(
                                    source = fullResSource,
                                    transform = stateSnapshot.transform,
                                    adjustments = stateSnapshot.adjustments,
                                    preset = stateSnapshot.filterPreset,
                                    strokes = stateSnapshot.strokes,
                                    filterIntensity = stateSnapshot.filterIntensity,
                                    recycleSource = true,
                                )
                                MediaStoreExportHelper.saveBitmapToPictures(
                                    context = appContext,
                                    bitmap = rendered,
                                    filePrefix = "QING_EDIT",
                                    exifSourceUri = media.contentUri.toUri(),
                                )
                            } finally {
                                if (rendered != null && !rendered.isRecycled) {
                                    rendered.recycle()
                                }
                            }
                        },
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Rendering or saving failures (including OutOfMemoryError on very
                // large images) are a failed save, not a crash.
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
        loadImageJob?.cancel()
        previewRenderJob?.cancel()
        pickerObserverJob?.cancel()
        // Bitmaps are not recycled synchronously: a still-running render job or
        // a Compose frame may read them after this clear; dropping the state
        // references lets GC reclaim them once those readers finish.
        setState {
            copy(
                originalBitmap = null,
                stageBitmap = null,
                filterThumbBitmap = null,
            )
        }
    }
}

internal val IMAGE_EXPORT_EDGE_STEPS = intArrayOf(8192, 4096, 2048)

internal inline fun exportEditedBitmapWithOomFallback(
    edgeSteps: IntArray = IMAGE_EXPORT_EDGE_STEPS,
    loadSource: (maxEdgePx: Int) -> Bitmap?,
    renderAndSave: (Bitmap) -> Uri?,
): Uri? {
    for (maxEdge in edgeSteps) {
        var source: Bitmap? = null
        try {
            source = loadSource(maxEdge) ?: continue
            renderAndSave(source)?.let { return it }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: OutOfMemoryError) {
            // Step down to the next max-edge budget and retry.
        } finally {
            source?.let { if (!it.isRecycled) it.recycle() }
        }
    }
    return null
}
