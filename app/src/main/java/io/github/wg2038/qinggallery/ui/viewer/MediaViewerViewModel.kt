package io.github.wg2038.qinggallery.ui.viewer

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.ExifMetadata
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.AlbumAggregationUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * MVI ViewModel managing fullscreen media paging, embedded video mute preference,
 * lazy EXIF/Geocoder inspection, and native MediaStore favorite/trash confirmations.
 */
class MediaViewerViewModel(
    private val initialMediaId: Long,
    private val sourceScope: String = "timeline",
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val exifResolver: LocalExifResolver,
) : MviViewModel<MediaViewerUiState, MediaViewerIntent, MediaViewerEffect>(
    initialState = MediaViewerUiState(initialMediaId = initialMediaId),
) {

    private var exifJob: Job? = null
    private var lastAnchorId: Long = initialMediaId

    init {
        loadVideoPreferences()
        observeLibrary()
    }

    private fun loadVideoPreferences() {
        viewModelScope.launch {
            val defaultMuted = preferencesRepository.videoDefaultMuted.first()
            val autoPlay = preferencesRepository.videoAutoPlay.first()
            setState {
                copy(
                    isMuted = defaultMuted,
                    autoPlayVideo = autoPlay,
                )
            }
        }
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            val flow = if (sourceScope == "timeline") {
                mediaRepository.observeTimelineMedia()
            } else {
                mediaRepository.observeAllIndexedMedia().map { all -> filterByScope(all, sourceScope) }
            }
            flow.collect { items ->
                if (items.isEmpty()) {
                    if (currentState.hasLoadedLibrary) {
                        sendEffect(MediaViewerEffect.CloseViewer)
                    }
                    setState {
                        copy(items = emptyList(), hasLoadedLibrary = true)
                    }
                    return@collect
                }

                val targetId = currentState.currentMedia?.id ?: lastAnchorId
                val resolvedIdx = items.indexOfFirst { it.id == targetId }
                    .let { idx ->
                        if (idx >= 0) idx else currentState.currentIndex.coerceIn(0, items.lastIndex)
                    }
                lastAnchorId = items[resolvedIdx].id

                setState {
                    copy(
                        items = items,
                        currentIndex = resolvedIdx,
                        hasLoadedLibrary = true,
                    )
                }

                if (currentState.showExifSheet) {
                    loadExifForCurrent()
                }
            }
        }
    }

    override fun onIntent(intent: MediaViewerIntent) {
        when (intent) {
            is MediaViewerIntent.PageChanged -> {
                val safeIdx = intent.pageIndex.coerceIn(0, (currentState.items.size - 1).coerceAtLeast(0))
                val item = currentState.items.getOrNull(safeIdx)
                if (item != null) {
                    lastAnchorId = item.id
                }
                setState {
                    copy(
                        currentIndex = safeIdx,
                        currentExif = if (currentExif?.mediaId == item?.id) currentExif else null,
                    )
                }
                if (currentState.showExifSheet) {
                    loadExifForCurrent()
                }
            }

            MediaViewerIntent.ToggleChrome -> {
                setState { copy(showChrome = !showChrome) }
            }

            MediaViewerIntent.ToggleMute -> {
                setState { copy(isMuted = !isMuted) }
            }

            MediaViewerIntent.OpenExifSheet -> {
                setState { copy(showExifSheet = true) }
                loadExifForCurrent()
            }

            MediaViewerIntent.CloseExifSheet -> {
                setState { copy(showExifSheet = false) }
            }

            MediaViewerIntent.ShareCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                sendEffect(MediaViewerEffect.LaunchShareChooser(item))
            }

            MediaViewerIntent.ToggleFavoriteCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                val targetFav = !item.isFavorite
                val sender = SystemMediaRequests.createFavoriteIntentSender(
                    context = appContext,
                    uris = listOf(item.contentUri.toUri()),
                    isFavorite = targetFav,
                ) ?: return
                sendEffect(
                    MediaViewerEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = if (targetFav) ViewerWriteAction.FAVORITE else ViewerWriteAction.UNFAVORITE,
                        targetId = item.id,
                    ),
                )
            }

            MediaViewerIntent.TrashCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                val sender = SystemMediaRequests.createTrashIntentSender(
                    context = appContext,
                    uris = listOf(item.contentUri.toUri()),
                    isTrashed = true,
                ) ?: return
                sendEffect(
                    MediaViewerEffect.LaunchSystemIntentSender(
                        intentSender = sender,
                        action = ViewerWriteAction.TRASH,
                        targetId = item.id,
                    ),
                )
            }

            MediaViewerIntent.SetWallpaperClicked -> {
                val item = currentState.currentMedia ?: return
                sendEffect(MediaViewerEffect.LaunchWallpaperChooser(item))
            }

            is MediaViewerIntent.CopyTextClicked -> {
                sendEffect(MediaViewerEffect.CopyToClipboard("QingGallery", intent.text))
                sendEffect(MediaViewerEffect.ShowMessage(R.string.exif_copied_message))
            }

            is MediaViewerIntent.CopyExifSummaryClicked -> {
                val summary = formatSummaryForClipboard(intent.metadata)
                sendEffect(MediaViewerEffect.CopyToClipboard("ExifDetails", summary))
                sendEffect(MediaViewerEffect.ShowMessage(R.string.exif_copied_message))
            }

            is MediaViewerIntent.SystemWriteCompleted -> {
                handleSystemWriteResult(intent)
            }
        }
    }

    private fun filterByScope(allItems: List<MediaItem>, scope: String): List<MediaItem> {
        val aggregator = AlbumAggregationUseCase()
        return when {
            scope == "all" -> allItems.filter { !it.isTrashed }
            scope == "QUICK_FAVORITES" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.FAVORITES)
            scope == "QUICK_TRASH" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.TRASH)
            scope == "QUICK_VIDEOS" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.VIDEOS)
            scope == "QUICK_SCREENSHOTS" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.SCREENSHOTS)
            scope == "QUICK_GIFS" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.GIFS)
            scope == "QUICK_DOCUMENTS" -> aggregator.filterForQuickCollection(allItems, QuickCollectionType.DOCUMENTS)
            scope.startsWith("bucket_") -> {
                val bucketId = scope.removePrefix("bucket_").toLongOrNull()
                if (bucketId == null) allItems else allItems.filter { !it.isTrashed && it.bucketId == bucketId }
            }
            else -> allItems.filter { !it.isTrashed }
        }
    }

    private fun loadExifForCurrent() {
        val item = currentState.currentMedia ?: return
        if (currentState.currentExif?.mediaId == item.id) return

        exifJob?.cancel()
        exifJob = viewModelScope.launch {
            setState { copy(isLoadingExif = true) }
            val resolved = exifResolver.resolve(item)
            if (resolved.latitude != null && resolved.longitude != null &&
                (item.latitude == null || item.locationLabel.isNullOrBlank())
            ) {
                mediaRepository.updateLocationMetadata(
                    id = item.id,
                    latitude = resolved.latitude,
                    longitude = resolved.longitude,
                    locationLabel = resolved.resolvedLocation,
                )
            }
            if (currentState.currentMedia?.id == item.id) {
                setState {
                    copy(
                        isLoadingExif = false,
                        currentExif = resolved,
                    )
                }
            }
        }
    }

    private fun handleSystemWriteResult(intent: MediaViewerIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_system_action_cancelled))
            return
        }

        viewModelScope.launch {
            when (intent.action) {
                ViewerWriteAction.FAVORITE -> {
                    mediaRepository.applyFavoriteState(listOf(intent.targetId), isFavorite = true)
                    sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                ViewerWriteAction.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(listOf(intent.targetId), isFavorite = false)
                    sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                ViewerWriteAction.TRASH -> {
                    val currentItems = currentState.items
                    val idx = currentItems.indexOfFirst { it.id == intent.targetId }
                    val nextAnchor = currentItems.getOrNull(idx + 1) ?: currentItems.getOrNull(idx - 1)
                    if (nextAnchor != null) {
                        lastAnchorId = nextAnchor.id
                    }
                    mediaRepository.applyTrashedState(listOf(intent.targetId), isTrashed = true)
                    if (nextAnchor == null) {
                        sendEffect(MediaViewerEffect.CloseViewer)
                    }
                }
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }

    private fun formatSummaryForClipboard(meta: ExifMetadata): String = buildString {
        appendLine(meta.displayName)
        appendLine(meta.dateTimeFormatted)
        meta.cameraName?.let { appendLine(it) }
        val specs = listOfNotNull(
            meta.apertureFormatted,
            meta.shutterSpeedFormatted,
            meta.isoFormatted,
            meta.focalLengthFormatted,
        ).joinToString(" · ")
        if (specs.isNotEmpty()) appendLine(specs)
        appendLine("${meta.resolutionText} · ${meta.fileSizeFormatted}")
        meta.resolvedLocation?.let { appendLine(it) }
        meta.coordinatesFormatted?.let { appendLine(it) }
        append(meta.storagePathText)
    }
}
