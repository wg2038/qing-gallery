package io.github.wg2038.qinggallery.ui.collage

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.media.CollageAndStitchRenderer
import io.github.wg2038.qinggallery.data.media.MediaStoreExportHelper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.CollageLayoutEngine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class CollageViewModel(
    private val initialSelectedIds: List<Long>,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<CollageUiState, CollageIntent, CollageEffect>(
    CollageUiState(showMediaPicker = initialSelectedIds.size < 2),
) {
    private var initialApplied = false

    init {
        mediaRepository.observeAllIndexedMedia()
            .onEach { allMedia ->
                val images = allMedia.filter { !it.isTrashed && it.mediaType == MediaType.IMAGE }
                setState { copy(availableImages = images) }
                if (!initialApplied && initialSelectedIds.size >= 2) {
                    val map = images.associateBy { it.id }
                    val ordered = initialSelectedIds.mapNotNull { map[it] }.take(9)
                    if (ordered.size >= 2) {
                        initialApplied = true
                        applySelectedImages(ordered)
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: CollageIntent) {
        when (intent) {
            is CollageIntent.ConfirmPickedIds -> {
                val map = currentState.availableImages.associateBy { it.id }
                val ordered = intent.ids.mapNotNull { map[it] }.take(9)
                if (ordered.size >= 2) {
                    applySelectedImages(ordered)
                    setState { copy(showMediaPicker = false) }
                }
            }
            CollageIntent.OpenMediaPicker -> setState { copy(showMediaPicker = true) }
            CollageIntent.DismissMediaPicker -> setState { copy(showMediaPicker = false) }
            is CollageIntent.SelectTemplate -> {
                val count = currentState.selectedImages.size
                if (count >= 2) {
                    val slots = CollageLayoutEngine.generateSlots(count, intent.index)
                    setState { copy(templateIndex = intent.index, slots = slots, swapSourceIndex = null) }
                }
            }
            is CollageIntent.SelectAspectRatio -> setState { copy(aspectRatio = intent.ratio) }
            is CollageIntent.SetSpacing -> setState { copy(spacingDp = intent.dp.coerceIn(0f, 24f)) }
            is CollageIntent.SetCornerRadius -> setState { copy(cornerRadiusDp = intent.dp.coerceIn(0f, 32f)) }
            is CollageIntent.SelectBackgroundColor -> setState { copy(backgroundArgb = intent.argb) }
            is CollageIntent.TapSlotToSwap -> handleSwapTap(intent.index)
            CollageIntent.SaveCollageClicked -> exportCollage()
        }
    }

    private fun applySelectedImages(images: List<MediaItem>) {
        val slots = CollageLayoutEngine.generateSlots(images.size, templateIndex = 0)
        setState {
            copy(
                selectedImages = images,
                templateIndex = 0,
                slots = slots,
                swapSourceIndex = null,
            )
        }
    }

    private fun handleSwapTap(index: Int) {
        val src = currentState.swapSourceIndex
        val list = currentState.selectedImages.toMutableList()
        if (index !in list.indices) return
        if (src == null) {
            setState { copy(swapSourceIndex = index) }
        } else if (src == index) {
            setState { copy(swapSourceIndex = null) }
        } else {
            val tmp = list[src]
            list[src] = list[index]
            list[index] = tmp
            setState { copy(selectedImages = list, swapSourceIndex = null) }
        }
    }

    private fun exportCollage() {
        val state = currentState
        if (state.isSaving || state.selectedImages.size < 2) return
        setState { copy(isSaving = true) }

        viewModelScope.launch(dispatchers.io) {
            val bmp = CollageAndStitchRenderer.renderCollageBitmap(
                context = appContext,
                items = state.selectedImages,
                slots = state.slots,
                aspectRatio = state.aspectRatio,
                spacingPx = (state.spacingDp * 4.5f).toInt(),
                cornerRadiusPx = state.cornerRadiusDp * 4.5f,
                backgroundColorArgb = state.backgroundArgb,
                canvasWidthPx = 1600,
            )
            val saved = MediaStoreExportHelper.saveBitmapToPictures(
                context = appContext,
                bitmap = bmp,
                filePrefix = "QING_COLLAGE",
            )
            bmp.recycle()
            if (saved != null) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                setState { copy(isSaving = false) }
                sendEffect(CollageEffect.SavedAndFinished)
            } else {
                setState { copy(isSaving = false) }
                sendEffect(CollageEffect.ShowMessage(R.string.editor_save_failed))
            }
        }
    }
}
