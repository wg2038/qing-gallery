package io.github.wg2038.qinggallery.ui.collage

import android.graphics.Color as AndroidColor
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.CollageAspectRatio
import io.github.wg2038.qinggallery.domain.usecase.CollageLayoutEngine
import io.github.wg2038.qinggallery.domain.usecase.CollageSlot

data class CollageUiState(
    val availableImages: List<MediaItem> = emptyList(),
    val selectedImages: List<MediaItem> = emptyList(),
    val showMediaPicker: Boolean = false,
    val templateIndex: Int = 0,
    val slots: List<CollageSlot> = emptyList(),
    val aspectRatio: CollageAspectRatio = CollageAspectRatio.RATIO_3_4,
    val spacingDp: Float = 8f,
    val cornerRadiusDp: Float = 14f,
    val backgroundArgb: Int = AndroidColor.WHITE,
    val swapSourceIndex: Int? = null,
    val isSaving: Boolean = false,
) : UiState {
    val templateCount: Int
        get() = if (selectedImages.size >= 2) CollageLayoutEngine.templateCountFor(selectedImages.size) else 0
}

sealed interface CollageIntent : UiIntent {
    data class ConfirmPickedIds(val ids: List<Long>) : CollageIntent
    data object OpenMediaPicker : CollageIntent
    data object DismissMediaPicker : CollageIntent
    data class SelectTemplate(val index: Int) : CollageIntent
    data class SelectAspectRatio(val ratio: CollageAspectRatio) : CollageIntent
    data class SetSpacing(val dp: Float) : CollageIntent
    data class SetCornerRadius(val dp: Float) : CollageIntent
    data class SelectBackgroundColor(val argb: Int) : CollageIntent
    data class TapSlotToSwap(val index: Int) : CollageIntent
    data object SaveCollageClicked : CollageIntent
}

sealed interface CollageEffect : UiEffect {
    data class ShowMessage(val messageRes: Int) : CollageEffect
    data object SavedAndFinished : CollageEffect
}
