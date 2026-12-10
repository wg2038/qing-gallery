package io.github.wg2038.qinggallery.ui.editor

import android.graphics.Bitmap
import androidx.core.graphics.toColorInt
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.CropHandle
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterCategory
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorTransformState
import io.github.wg2038.qinggallery.domain.usecase.MarkupStroke
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import io.github.wg2038.qinggallery.domain.usecase.NormalizedPoint

enum class EditorTab {
    CROP,
    FILTER,
    ADJUST,
    MARKUP,
}

enum class AdjustSliderKind {
    BRIGHTNESS,
    CONTRAST,
    SATURATION,
    HIGHLIGHTS,
    SHADOWS,
    WARMTH,
    SHARPNESS,
}

data class ImageEditorUiState(
    val selectedMedia: MediaItem? = null,
    val availableImages: List<MediaItem> = emptyList(),
    val showMediaPicker: Boolean = false,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val activeTab: EditorTab = EditorTab.CROP,
    // True after the explicit Apply-crop action: the crop tab then previews the cropped stage
    // (instead of the uncropped stage with the draft overlay) until the user toggles back to
    // adjusting. The draft rect itself lives in transform.cropRect either way.
    val isCropApplied: Boolean = false,
    val isComparingOriginal: Boolean = false,
    val transform: EditorTransformState = EditorTransformState(),
    val adjustments: EditorAdjustments = EditorAdjustments(),
    val activeAdjustKind: AdjustSliderKind = AdjustSliderKind.BRIGHTNESS,
    val filterPreset: EditorFilterPreset = EditorFilterPreset.ORIGINAL,
    val filterIntensity: Float = 1f,
    val filterCategory: EditorFilterCategory = EditorFilterCategory.ALL,
    val markupTool: MarkupTool = MarkupTool.BRUSH,
    val markupColorArgb: Int = "#FF5252".toColorInt(),
    val markupWidthFraction: Float = 0.014f,
    val markupPaletteExpanded: Boolean = false,
    val strokes: List<MarkupStroke> = emptyList(),
    val redoStrokes: List<MarkupStroke> = emptyList(),
    val originalBitmap: Bitmap? = null,
    val stageBitmap: Bitmap? = null,
    val filterThumbBitmap: Bitmap? = null,
    val colorMatrix4x5: FloatArray = FloatArray(20),
) : UiState {
    val hasAnyEdits: Boolean
        get() = transform.hasGeometricChanges ||
            !adjustments.isDefault ||
            (filterPreset != EditorFilterPreset.ORIGINAL && filterIntensity > 0.005f) ||
            strokes.isNotEmpty()

    val currentStageAspect: Float
        get() {
            val orig = originalBitmap
            if (orig != null && orig.width > 0 && orig.height > 0) {
                val baseAspect = orig.width.toFloat() / orig.height.toFloat()
                return if ((transform.rotationQuarterTurns % 2) != 0) 1f / baseAspect else baseAspect
            }
            val stage = stageBitmap ?: return 1f
            return if (stage.height > 0) stage.width.toFloat() / stage.height.toFloat() else 1f
        }

    val canSwapCropAspect: Boolean
        get() = transform.cropPreset.isSwappable(currentStageAspect)
}

sealed interface ImageEditorIntent : UiIntent {
    data class PickImage(val media: MediaItem) : ImageEditorIntent
    data object OpenMediaPicker : ImageEditorIntent
    data object DismissMediaPicker : ImageEditorIntent
    data class SelectTab(val tab: EditorTab) : ImageEditorIntent
    data class SetComparingOriginal(val active: Boolean) : ImageEditorIntent
    data object Rotate90Clockwise : ImageEditorIntent
    data object ToggleFlipHorizontal : ImageEditorIntent
    data class SetStraighten(val degrees: Float) : ImageEditorIntent
    data class SelectCropPreset(val preset: CropAspectPreset) : ImageEditorIntent
    data object SwapCropAspect : ImageEditorIntent
    data class DragCropHandle(
        val handle: CropHandle,
        val dxFraction: Float,
        val dyFraction: Float,
    ) : ImageEditorIntent
    data object ToggleCropApplied : ImageEditorIntent
    data class SelectAdjustKind(val kind: AdjustSliderKind) : ImageEditorIntent
    data class UpdateAdjustmentValue(val kind: AdjustSliderKind, val value: Float) : ImageEditorIntent
    data class SelectFilterPreset(val preset: EditorFilterPreset) : ImageEditorIntent
    data class SetFilterIntensity(val intensity: Float) : ImageEditorIntent
    data class SelectFilterCategory(val category: EditorFilterCategory) : ImageEditorIntent
    data class SelectMarkupTool(val tool: MarkupTool) : ImageEditorIntent
    data class SelectMarkupColor(val argb: Int) : ImageEditorIntent
    data class SetMarkupWidth(val widthFraction: Float) : ImageEditorIntent
    data class SetMarkupPaletteExpanded(val expanded: Boolean) : ImageEditorIntent
    data class CommitStroke(val points: List<NormalizedPoint>) : ImageEditorIntent
    data object UndoStroke : ImageEditorIntent
    data object RedoStroke : ImageEditorIntent
    data object ResetAllEdits : ImageEditorIntent
    data object SaveCopyClicked : ImageEditorIntent
}

sealed interface ImageEditorEffect : UiEffect {
    data class ShowMessage(val messageRes: Int) : ImageEditorEffect
    data class SavedAndFinished(val savedUri: String) : ImageEditorEffect
}
