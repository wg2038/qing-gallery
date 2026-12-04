package io.github.wg2038.qinggallery.ui.stitch

import android.graphics.Color as AndroidColor
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.StitchOrientation

data class LongStitchUiState(
    val availableImages: List<MediaItem> = emptyList(),
    val orderedImages: List<MediaItem> = emptyList(),
    val showMediaPicker: Boolean = false,
    val orientation: StitchOrientation = StitchOrientation.VERTICAL,
    val spacingDp: Float = 0f,
    val backgroundArgb: Int = AndroidColor.WHITE,
    val isSaving: Boolean = false,
) : UiState

sealed interface LongStitchIntent : UiIntent {
    data class ConfirmPickedIds(val ids: List<Long>) : LongStitchIntent
    data object OpenMediaPicker : LongStitchIntent
    data object DismissMediaPicker : LongStitchIntent
    data class SelectOrientation(val orientation: StitchOrientation) : LongStitchIntent
    data class SetSpacing(val dp: Float) : LongStitchIntent
    data class SelectBackgroundColor(val argb: Int) : LongStitchIntent
    data class MoveItemUp(val index: Int) : LongStitchIntent
    data class MoveItemDown(val index: Int) : LongStitchIntent
    data class RemoveItemAt(val index: Int) : LongStitchIntent
    data object SaveStitchClicked : LongStitchIntent
}

sealed interface LongStitchEffect : UiEffect {
    data class ShowMessage(val messageRes: Int) : LongStitchEffect
    data object SavedAndFinished : LongStitchEffect
}
