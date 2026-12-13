package io.github.wg2038.qinggallery.ui.viewer

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.data.exif.LocalExifResolver
import io.github.wg2038.qinggallery.data.media.MotionPhotoExtractor
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settle time before the current page's EXIF is warmed in the background; fast paging never pays
 * for metadata it swipes past, while still resolving early enough before a swipe-up.
 */
private const val EXIF_PRELOAD_DEBOUNCE_MS = 300L

/**
 * Motion-photo probing reads the whole file to find the appended video, so it is staged after the
 * shared-element entrance instead of competing with its final frames.
 */
private const val MOTION_PROBE_DEBOUNCE_MS = 380L

/**
 * Maps a viewer source scope to the exact library stream it was opened from.
 * Quick collections must keep their own scope instead of falling back to the whole gallery.
 */
internal fun resolveViewerScopeFlow(
    sourceScope: String,
    mediaRepository: MediaRepository,
): Flow<List<MediaItem>> = when {
    sourceScope == "timeline" -> mediaRepository.observeTimelineMedia()
    sourceScope == "all" -> mediaRepository.observeActiveMedia()
    sourceScope == "QUICK_FAVORITES" -> mediaRepository.observeFavoritesMedia()
    sourceScope == "QUICK_TRASH" -> mediaRepository.observeTrashedMedia()
    sourceScope == "QUICK_VIDEOS" -> mediaRepository.observeMediaByType(MediaType.VIDEO)
    sourceScope == "QUICK_SCREENSHOTS" -> mediaRepository.observeScreenshotsMedia()
    sourceScope == "QUICK_GIFS" -> mediaRepository.observeGifsMedia()
    sourceScope == "QUICK_DOWNLOADS" -> mediaRepository.observeDownloadsMedia()
    sourceScope.startsWith("place_") -> {
        val placeKey = sourceScope.removePrefix("place_")
        mediaRepository.observeGeotaggedMedia().map { items ->
            LocationClusterUseCase.filterByPlaceKey(items, placeKey)
        }
    }
    sourceScope.startsWith("bucket_") -> {
        val bucketId = sourceScope.removePrefix("bucket_").toLongOrNull()
        if (bucketId != null) {
            mediaRepository.observeMediaByBucket(bucketId)
        } else {
            mediaRepository.observeActiveMedia()
        }
    }
    else -> mediaRepository.observeActiveMedia()
}

/**
 * MVI ViewModel managing fullscreen media paging, Motion Photos, privacy-stripped sharing,
 * embedded video mute preference, lazy EXIF/Geocoder inspection, and native MediaStore requests.
 */
class MediaViewerViewModel(
    private val initialMediaId: Long,
    private val sourceScope: String = "timeline",
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val exifResolver: LocalExifResolver,
    private val motionPhotoExtractor: MotionPhotoExtractor,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<MediaViewerUiState, MediaViewerIntent, MediaViewerEffect>(
    initialState = MediaViewerUiState(
        initialMediaId = initialMediaId,
        isTrashScope = sourceScope == "QUICK_TRASH" || sourceScope.equals("trash", ignoreCase = true),
    ),
) {

    private var exifJob: Job? = null
    private var exifPreloadJob: Job? = null
    private var exifPreloadMediaId: Long? = null
    private var motionProbeJob: Job? = null
    private var motionPlaybackJob: Job? = null
    private var lastAnchorId: Long = initialMediaId
    // Explicit jump-back target after undoing a trash: the restored item must
    // win over the page the viewer slid to while it was gone, which the
    // plain currentMedia/lastAnchor resolution would otherwise keep.
    private var pendingRestoreTargetId: Long? = null
    // Explicit neighbor target chosen right before trashing/restoring/deleting the
    // active item, so currentState.currentMedia cannot short-circuit it when the list shifts.
    private var pendingAnchorId: Long? = null

    init {
        loadPreferences()
        observeLibrary()
    }

    private fun loadPreferences() {
        viewModelScope.launch {
            val defaultMuted = preferencesRepository.videoDefaultMuted.first()
            val autoPlay = preferencesRepository.videoAutoPlay.first()
            val stripExif = preferencesRepository.stripExifOnShare.first()
            setState {
                copy(
                    isMuted = defaultMuted,
                    autoPlayVideo = autoPlay,
                    stripExifOnShare = stripExif,
                )
            }
        }
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            val flow = resolveViewerScopeFlow(sourceScope, mediaRepository)
            flow.collect { items ->
                if (items.isEmpty()) {
                    pendingAnchorId = null
                    pendingRestoreTargetId = null
                    motionPlaybackJob?.cancel()
                    motionProbeJob?.cancel()
                    exifPreloadJob?.cancel()
                    exifJob?.cancel()
                    if (currentState.hasLoadedLibrary) sendEffect(MediaViewerEffect.CloseViewer)
                    setState {
                        copy(
                            items = emptyList(),
                            hasLoadedLibrary = true,
                            currentExif = null,
                            isLoadingExif = false,
                            isMotionPlaying = false,
                            isMotionLoop = false,
                            motionPreviewFile = null,
                            currentMotionInfo = null,
                            currentMotionMediaId = null,
                        )
                    }
                    return@collect
                }
                val wasLoaded = currentState.hasLoadedLibrary
                val previousIndex = currentState.currentIndex
                val previousMediaId = currentState.currentMedia?.id
                val restoreTargetId = pendingRestoreTargetId
                val anchorTargetId = pendingAnchorId
                val targetId = restoreTargetId ?: anchorTargetId ?: previousMediaId ?: lastAnchorId
                val hitIndex = items.indexOfFirst { it.id == targetId }
                if (restoreTargetId != null && hitIndex >= 0) {
                    pendingRestoreTargetId = null
                } else if (restoreTargetId == null && anchorTargetId != null &&
                    (hitIndex >= 0 || (previousMediaId != null && items.none { it.id == previousMediaId }))
                ) {
                    pendingAnchorId = null
                }
                val resolvedIdx = if (hitIndex >= 0) hitIndex else previousIndex.coerceIn(0, items.lastIndex)
                val resolvedMedia = items[resolvedIdx]
                val mediaChanged = resolvedMedia.id != previousMediaId
                if (mediaChanged) {
                    motionPlaybackJob?.cancel()
                    motionProbeJob?.cancel()
                    exifPreloadJob?.cancel()
                    exifJob?.cancel()
                }
                lastAnchorId = resolvedMedia.id
                setState {
                    if (mediaChanged) {
                        copy(
                            items = items,
                            currentIndex = resolvedIdx,
                            hasLoadedLibrary = true,
                            currentExif = if (currentExif?.mediaId == resolvedMedia.id) currentExif else null,
                            isLoadingExif = false,
                            isMotionPlaying = false,
                            isMotionLoop = false,
                            motionPreviewFile = null,
                            currentMotionInfo = null,
                            currentMotionMediaId = null,
                        )
                    } else {
                        copy(
                            items = items,
                            currentIndex = resolvedIdx,
                            hasLoadedLibrary = true,
                        )
                    }
                }
                val shouldScrollPager = (restoreTargetId != null && hitIndex >= 0) ||
                    (wasLoaded && resolvedIdx != previousIndex)
                if (shouldScrollPager) {
                    // Keep the pager locked onto the resolved item when items are
                    // inserted/removed before the current page or restored from trash.
                    sendEffect(MediaViewerEffect.ScrollToPage(resolvedIdx))
                }
                probeMotionPhotoFor(resolvedMedia)
                scheduleExifPreload()
                if (currentState.showExifSheet) loadExifForCurrent()
            }
        }
    }

    override fun onIntent(intent: MediaViewerIntent) {
        when (intent) {
            is MediaViewerIntent.PageChanged -> {
                motionPlaybackJob?.cancel()
                // Manual paging supersedes any pending jump-back or neighbor anchor target.
                pendingRestoreTargetId = null
                pendingAnchorId = null
                val safeIdx = intent.pageIndex.coerceIn(0, (currentState.items.size - 1).coerceAtLeast(0))
                val item = currentState.items.getOrNull(safeIdx)
                if (item != null) {
                    lastAnchorId = item.id
                }
                setState {
                    copy(
                        currentIndex = safeIdx,
                        currentExif = if (currentExif?.mediaId == item?.id) currentExif else null,
                        isMotionPlaying = false,
                        isMotionLoop = false,
                        currentMotionInfo = if (currentMotionMediaId == item?.id) currentMotionInfo else null,
                        motionPreviewFile = if (currentMotionMediaId == item?.id) motionPreviewFile else null,
                    )
                }
                if (item != null) {
                    probeMotionPhotoFor(item)
                }
                scheduleExifPreload()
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
                viewModelScope.launch {
                    val strip = if (ExifStripper.supportsMetadataStrip(item)) {
                        preferencesRepository.stripExifOnShare.first()
                    } else {
                        false
                    }
                    if (!strip) {
                        sendEffect(MediaViewerEffect.LaunchShareChooser(item, item.contentUri.toUri()))
                        return@launch
                    }
                    val uri = ExifStripper.createShareUri(
                        context = appContext,
                        item = item,
                        stripMetadata = true,
                        dispatchers = dispatchers,
                    )
                    if (uri != null) {
                        val shareItem = ExifStripper.shareItemWithAdjustedMime(item, uri)
                        sendEffect(MediaViewerEffect.LaunchShareChooser(shareItem, uri))
                    } else {
                        sendEffect(MediaViewerEffect.ShowMessage(R.string.viewer_action_failed))
                    }
                }
            }

            is MediaViewerIntent.StripExifShareChanged -> {
                setState { copy(stripExifOnShare = intent.strip) }
                viewModelScope.launch {
                    preferencesRepository.setStripExifOnShare(intent.strip)
                }
            }

            MediaViewerIntent.ConfirmShareClicked -> {
                val item = currentState.currentMedia ?: return
                val strip = currentState.stripExifOnShare
                setState { copy(showShareSheet = false) }
                viewModelScope.launch {
                    val uri = ExifStripper.createShareUri(
                        context = appContext,
                        item = item,
                        stripMetadata = strip,
                        dispatchers = dispatchers,
                    )
                    if (uri != null) {
                        val shareItem = if (strip) {
                            ExifStripper.shareItemWithAdjustedMime(item, uri)
                        } else {
                            item
                        }
                        sendEffect(MediaViewerEffect.LaunchShareChooser(shareItem, uri))
                    } else {
                        sendEffect(MediaViewerEffect.ShowMessage(R.string.viewer_action_failed))
                    }
                }
            }

            MediaViewerIntent.CloseShareSheet -> setState { copy(showShareSheet = false) }

            MediaViewerIntent.ToggleFavoriteCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                val targetFav = !item.isFavorite
                val uris = listOf(item.contentUri.toUri())
                viewModelScope.launch {
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = targetFav)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.applyFavoriteState(listOf(item.id), isFavorite = targetFav)
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val sender = SystemMediaRequests.createFavoriteIntentSender(
                        context = appContext,
                        uris = failedUris,
                        isFavorite = targetFav,
                    ) ?: return@launch
                    sendEffect(
                        MediaViewerEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = if (targetFav) ViewerWriteAction.FAVORITE else ViewerWriteAction.UNFAVORITE,
                            targetId = item.id,
                        ),
                    )
                }
            }

            MediaViewerIntent.TrashCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                executeTrashCurrent(item)
            }

            MediaViewerIntent.RestoreCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                executeRestoreCurrent(item)
            }

            MediaViewerIntent.DeleteForeverCurrentClicked -> {
                val item = currentState.currentMedia ?: return
                setState { copy(pendingPermanentDeleteItem = item) }
            }

            MediaViewerIntent.ConfirmPermanentDeleteCurrentClicked -> {
                val item = currentState.pendingPermanentDeleteItem ?: return
                setState { copy(pendingPermanentDeleteItem = null) }
                executeDeleteForeverCurrent(item)
            }

            MediaViewerIntent.DismissPermanentDeleteDialog -> {
                setState { copy(pendingPermanentDeleteItem = null) }
            }

            is MediaViewerIntent.UndoTrashClicked -> {
                val items = intent.items
                if (items.isEmpty()) return
                val ids = items.map { it.id }
                val uris = items.map { it.contentUri.toUri() }
                lastAnchorId = ids.first()
                pendingRestoreTargetId = ids.first()
                pendingAnchorId = null
                viewModelScope.launch {
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrashFailedUris(appContext, uris, isTrashed = false)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.applyTrashedState(ids, isTrashed = false)
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedIds = ids.filterIndexed { index, _ -> uris[index] in failedUris }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUris }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = failedUris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        MediaViewerEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = ViewerWriteAction.RESTORE,
                            targetId = failedIds.first(),
                        ),
                    )
                }
            }

            MediaViewerIntent.SetWallpaperClicked -> {
                val item = currentState.currentMedia ?: return
                setState { copy(wallpaperPreviewItem = item) }
            }

            MediaViewerIntent.CloseWallpaperPreview -> {
                setState { copy(wallpaperPreviewItem = null) }
            }

            MediaViewerIntent.ToggleMotionPlayback -> {
                if (!currentState.isCurrentMotionPhoto) return
                if (currentState.isMotionPlaying) {
                    motionPlaybackJob?.cancel()
                    setState { copy(isMotionPlaying = false, isMotionLoop = false) }
                } else {
                    startMotionPlayback(loop = false)
                }
            }

            MediaViewerIntent.StartMotionHoldPlayback -> {
                if (!currentState.isCurrentMotionPhoto) return
                startMotionPlayback(loop = true)
            }

            MediaViewerIntent.StopMotionPlayback -> {
                // Cancel even when playback never started: a long-press released
                // during extraction must not let the late completion start it.
                motionPlaybackJob?.cancel()
                if (currentState.isMotionPlaying) {
                    setState { copy(isMotionPlaying = false, isMotionLoop = false) }
                }
            }

            MediaViewerIntent.ExportMotionVideoClicked -> exportMotionAsset(extractStillOnly = false)
            MediaViewerIntent.ExtractStillFrameClicked -> exportMotionAsset(extractStillOnly = true)

            is MediaViewerIntent.CopyTextClicked -> {
                sendEffect(MediaViewerEffect.CopyToClipboard("QingGallery", intent.text))
            }

            is MediaViewerIntent.CopyExifSummaryClicked -> {
                val summary = MediaViewerHelpers.formatSummaryForClipboard(intent.metadata)
                sendEffect(MediaViewerEffect.CopyToClipboard("ExifDetails", summary))
            }

            is MediaViewerIntent.SystemWriteCompleted -> {
                handleSystemWriteResult(intent)
            }
        }
    }

    private fun executeTrashCurrent(item: MediaItem) {
        viewModelScope.launch {
            val uris = listOf(item.contentUri.toUri())
            val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrashFailedUris(
                        context = appContext,
                        uris = uris,
                        isTrashed = true,
                    )
                }
            } else {
                uris
            }
            if (failedUris.isEmpty()) {
                val nextAnchorId = selectNeighborAnchorBeforeRemoval(item.id)
                if (nextAnchorId != null) {
                    sendEffect(MediaViewerEffect.ShowTrashUndoSnackbar(listOf(item)))
                }
                mediaRepository.applyTrashedState(listOf(item.id), isTrashed = true)
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                return@launch
            }
            launchSystemTrashRequest(item)
        }
    }

    private fun executeRestoreCurrent(item: MediaItem) {
        viewModelScope.launch {
            val uris = listOf(item.contentUri.toUri())
            val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrashFailedUris(
                        context = appContext,
                        uris = uris,
                        isTrashed = false,
                    )
                }
            } else {
                uris
            }
            if (failedUris.isEmpty()) {
                selectNeighborAnchorBeforeRemoval(item.id)
                mediaRepository.applyTrashedState(listOf(item.id), isTrashed = false)
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                return@launch
            }
            val sender = SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = failedUris,
                isTrashed = false,
            ) ?: return@launch
            sendEffect(
                MediaViewerEffect.LaunchSystemIntentSender(
                    intentSender = sender,
                    action = ViewerWriteAction.RESTORE,
                    targetId = item.id,
                ),
            )
        }
    }

    private fun executeDeleteForeverCurrent(item: MediaItem) {
        viewModelScope.launch {
            val uris = listOf(item.contentUri.toUri())
            val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectDeleteFailedUris(
                        context = appContext,
                        uris = uris,
                    )
                }
            } else {
                uris
            }
            if (failedUris.isEmpty()) {
                selectNeighborAnchorBeforeRemoval(item.id)
                mediaRepository.removeDeletedIds(listOf(item.id))
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                return@launch
            }
            val sender = SystemMediaRequests.createDeleteIntentSender(
                context = appContext,
                uris = failedUris,
            ) ?: return@launch
            sendEffect(
                MediaViewerEffect.LaunchSystemIntentSender(
                    intentSender = sender,
                    action = ViewerWriteAction.DELETE_FOREVER,
                    targetId = item.id,
                ),
            )
        }
    }

    private fun launchSystemTrashRequest(item: MediaItem) {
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

    private fun exportMotionAsset(extractStillOnly: Boolean) {
        val item = currentState.currentMedia ?: return
        val info = currentState.currentMotionInfo ?: return
        viewModelScope.launch {
            val failureRes = MediaViewerHelpers.exportMotionAsset(
                extractor = motionPhotoExtractor,
                mediaRepository = mediaRepository,
                item = item,
                info = info,
                extractStillOnly = extractStillOnly,
            )
            if (failureRes != null) sendEffect(MediaViewerEffect.ShowMessage(failureRes))
        }
    }

    private fun probeMotionPhotoFor(item: MediaItem) {
        if (item.mediaType != MediaType.IMAGE) return
        if (currentState.currentMotionMediaId == item.id && currentState.currentMotionInfo != null) return
        motionProbeJob?.cancel()
        motionProbeJob = viewModelScope.launch {
            // Fast paging never pays for a page it swipes past, and the heavy scan lands after the
            // page has finished expanding.
            delay(MOTION_PROBE_DEBOUNCE_MS)
            if (currentState.currentMedia?.id != item.id) return@launch
            val info = motionPhotoExtractor.probe(item)
            if (currentState.currentMedia?.id == item.id) {
                setState { copy(currentMotionMediaId = item.id, currentMotionInfo = info, motionPreviewFile = null) }
            }
        }
    }

    private fun startMotionPlayback(loop: Boolean) {
        val item = currentState.currentMedia ?: return
        val info = currentState.currentMotionInfo ?: return
        motionPlaybackJob?.cancel()
        val existing = currentState.motionPreviewFile
        if (existing != null && existing.exists()) {
            setState { copy(isMotionPlaying = true, isMotionLoop = loop) }
            return
        }
        motionPlaybackJob = viewModelScope.launch {
            val preview = motionPhotoExtractor.extractPreviewVideoFile(item, info) ?: return@launch
            if (!isActive) return@launch
            if (currentState.currentMedia?.id == item.id) {
                setState { copy(motionPreviewFile = preview, isMotionPlaying = true, isMotionLoop = loop) }
            }
        }
    }

    /**
     * Warms the current page's metadata after a short settle delay, so opening the EXIF sheet finds
     * a ready value and expands once at its final height instead of growing from the placeholder.
     */
    private fun scheduleExifPreload() {
        val item = currentState.currentMedia ?: return
        if (currentState.currentExif?.mediaId == item.id) return
        // Library re-emissions (favorites, location sync, ...) must not restart a warm-up that is
        // already running for this page.
        if (exifPreloadJob?.isActive == true && exifPreloadMediaId == item.id) return

        exifPreloadJob?.cancel()
        exifPreloadMediaId = item.id
        exifPreloadJob = viewModelScope.launch {
            delay(EXIF_PRELOAD_DEBOUNCE_MS)
            if (currentState.currentMedia?.id != item.id) return@launch
            if (currentState.currentExif?.mediaId == item.id) return@launch
            val resolved = MediaViewerHelpers.resolveExifAndSyncLocation(
                exifResolver = exifResolver,
                mediaRepository = mediaRepository,
                item = item,
            )
            if (currentState.currentMedia?.id == item.id &&
                currentState.currentExif?.mediaId != item.id
            ) {
                setState { copy(isLoadingExif = false, currentExif = resolved) }
            }
        }
    }

    private fun loadExifForCurrent() {
        val item = currentState.currentMedia ?: return
        if (currentState.currentExif?.mediaId == item.id) {
            if (currentState.isLoadingExif) setState { copy(isLoadingExif = false) }
            return
        }

        // The user asked for the sheet now: drop the pending preload instead of racing it.
        exifPreloadJob?.cancel()
        exifJob?.cancel()
        exifJob = viewModelScope.launch {
            setState { copy(isLoadingExif = true) }
            val resolved = MediaViewerHelpers.resolveExifAndSyncLocation(
                exifResolver = exifResolver,
                mediaRepository = mediaRepository,
                item = item,
            )
            if (currentState.currentMedia?.id == item.id) {
                setState { copy(isLoadingExif = false, currentExif = resolved) }
            }
        }
    }

    private fun selectNeighborAnchorBeforeRemoval(targetId: Long): Long? {
        val idx = currentState.items.indexOfFirst { it.id == targetId }
        val nextAnchor = currentState.items.getOrNull(idx + 1)
            ?: currentState.items.getOrNull(idx - 1)
        if (nextAnchor != null) {
            lastAnchorId = nextAnchor.id
            pendingAnchorId = nextAnchor.id
        }
        return nextAnchor?.id
    }

    private fun handleSystemWriteResult(intent: MediaViewerIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            return
        }
        viewModelScope.launch {
            if (intent.action == ViewerWriteAction.TRASH ||
                intent.action == ViewerWriteAction.RESTORE ||
                intent.action == ViewerWriteAction.DELETE_FOREVER
            ) {
                selectNeighborAnchorBeforeRemoval(intent.targetId)
            }
            val nextAnchorId = MediaViewerHelpers.applySystemWriteResult(
                action = intent.action,
                targetId = intent.targetId,
                currentItems = currentState.items,
                mediaRepository = mediaRepository,
                onEmitEffect = ::sendEffect,
            )
            if (nextAnchorId != null) {
                lastAnchorId = nextAnchorId
            }
        }
    }
}
