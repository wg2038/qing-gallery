package io.github.wg2038.qinggallery.ui.stitch

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.CollageAndStitchRenderer
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class LongStitchViewModel(
    private val initialSelectedIds: List<Long>,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<LongStitchUiState, LongStitchIntent, LongStitchEffect>(
    LongStitchUiState(showMediaPicker = initialSelectedIds.size < 2),
) {
    private var initialApplied = false

    init {
        mediaRepository.observeAllIndexedMedia()
            .onEach { allMedia ->
                val images = allMedia.filter { !it.isTrashed && it.mediaType == MediaType.IMAGE }
                setState { copy(availableImages = images) }
                if (!initialApplied && initialSelectedIds.size >= 2) {
                    val map = images.associateBy { it.id }
                    val ordered = initialSelectedIds.mapNotNull { map[it] }.take(15)
                    if (ordered.size >= 2) {
                        initialApplied = true
                        setState { copy(orderedImages = ordered, showMediaPicker = false) }
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: LongStitchIntent) {
        when (intent) {
            is LongStitchIntent.ConfirmPickedIds -> {
                val map = currentState.availableImages.associateBy { it.id }
                val ordered = intent.ids.mapNotNull { map[it] }.take(15)
                if (ordered.size >= 2) {
                    setState { copy(orderedImages = ordered, showMediaPicker = false) }
                }
            }
            LongStitchIntent.OpenMediaPicker -> setState { copy(showMediaPicker = true) }
            LongStitchIntent.DismissMediaPicker -> setState { copy(showMediaPicker = false) }
            is LongStitchIntent.SelectOrientation -> setState { copy(orientation = intent.orientation) }
            is LongStitchIntent.SetSpacing -> setState { copy(spacingDp = intent.dp.coerceIn(0f, 24f)) }
            is LongStitchIntent.SelectBackgroundColor -> setState { copy(backgroundArgb = intent.argb) }
            is LongStitchIntent.MoveItemUp -> moveBy(intent.index, -1)
            is LongStitchIntent.MoveItemDown -> moveBy(intent.index, +1)
            is LongStitchIntent.RemoveItemAt -> {
                val list = currentState.orderedImages.toMutableList()
                if (list.size > 2 && intent.index in list.indices) {
                    list.removeAt(intent.index)
                    setState { copy(orderedImages = list) }
                }
            }
            LongStitchIntent.SaveStitchClicked -> exportLongStitch()
        }
    }

    private fun moveBy(index: Int, delta: Int) {
        val list = currentState.orderedImages.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        setState { copy(orderedImages = list) }
    }

    private fun exportLongStitch() {
        val state = currentState
        if (state.isSaving || state.orderedImages.size < 2) return
        setState { copy(isSaving = true) }

        viewModelScope.launch(dispatchers.io) {
            val bmp = CollageAndStitchRenderer.renderStitchBitmap(
                context = appContext,
                items = state.orderedImages,
                orientation = state.orientation,
                spacingPx = (state.spacingDp * 4f).toInt(),
                backgroundColorArgb = state.backgroundArgb,
                targetCrossSizePx = 1280,
            )
            val saved = MediaStoreExportHelper.saveBitmapToPictures(
                context = appContext,
                bitmap = bmp,
                filePrefix = "QING_STITCH",
            )
            bmp.recycle()
            if (saved != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                setState { copy(isSaving = false) }
                sendEffect(LongStitchEffect.SavedAndFinished)
            } else {
                setState { copy(isSaving = false) }
                sendEffect(LongStitchEffect.ShowMessage(R.string.editor_save_failed))
            }
        }
    }
}
