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
import io.github.wg2038.qinggallery.data.media.MotionPhotoInfo
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.MemoryScopeRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
    hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet()),
    memoryScopeRegistry: MemoryScopeRegistry? = null,
): Flow<List<MediaItem>> {
    fun Flow<List<MediaItem>>.excludingHiddenBuckets(): Flow<List<MediaItem>> =
        combine(this, hiddenBucketIds.distinctUntilChanged()) { items, hiddenIds ->
            if (hiddenIds.isEmpty()) items else items.filter { it.bucketId !in hiddenIds }
        }

    fun scopeByIds(ids: List<Long>): Flow<List<MediaItem>> {
        if (ids.isEmpty()) return flowOf(emptyList())
        val idSet = ids.toHashSet()
        return mediaRepository.observeActiveMedia().map { items ->
            val byId = HashMap<Long, MediaItem>(idSet.size)
            for (item in items) {
                if (!item.isTrashed && item.id in idSet) byId[item.id] = item
            }
            ids.mapNotNull { byId[it] }
        }.excludingHiddenBuckets()
    }

    return when {
        sourceScope == "timeline" -> mediaRepository.observeTimelineMedia()
        sourceScope == "all" -> mediaRepository.observeActiveMedia().excludingHiddenBuckets()
        sourceScope == "QUICK_FAVORITES" -> mediaRepository.observeFavoritesMedia().excludingHiddenBuckets()
        sourceScope == "QUICK_TRASH" -> mediaRepository.observeTrashedMedia().excludingHiddenBuckets()
        sourceScope == "QUICK_VIDEOS" -> mediaRepository.observeMediaByType(MediaType.VIDEO).excludingHiddenBuckets()
        sourceScope == "QUICK_SCREENSHOTS" -> mediaRepository.observeScreenshotsMedia().excludingHiddenBuckets()
        sourceScope == "QUICK_GIFS" -> mediaRepository.observeGifsMedia().excludingHiddenBuckets()
        sourceScope == "QUICK_DOWNLOADS" -> mediaRepository.observeDownloadsMedia().excludingHiddenBuckets()
        sourceScope.startsWith("ids_") -> {
            val ids = sourceScope.removePrefix("ids_")
                .split(',')
                .mapNotNull { it.trim().toLongOrNull() }
            scopeByIds(ids)
        }
        sourceScope.startsWith("scope_") -> {
            val key = sourceScope.removePrefix("scope_")
            scopeByIds(memoryScopeRegistry?.get(key).orEmpty())
        }
        sourceScope.startsWith("place_") -> {
            val placeKey = sourceScope.removePrefix("place_")
            mediaRepository.observeGeotaggedMedia().map { items ->
                LocationClusterUseCase.filterByPlaceKey(items, placeKey)
            }.excludingHiddenBuckets()
        }
        sourceScope.startsWith("bucket_") -> {
            val bucketId = sourceScope.removePrefix("bucket_").toLongOrNull()
            if (bucketId != null) {
                mediaRepository.observeMediaByBucket(bucketId)
            } else {
                mediaRepository.observeActiveMedia().excludingHiddenBuckets()
            }
        }
        else -> mediaRepository.observeActiveMedia().excludingHiddenBuckets()
    }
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
    private val memoryScopeRegistry: MemoryScopeRegistry? = null,
) : MviViewModel<MediaViewerUiState, MediaViewerIntent, MediaViewerEffect>(
    initialState = MediaViewerUiState(
        initialMediaId = initialMediaId,
        isTrashScope = sourceScope == "QUICK_TRASH" || sourceScope.equals("trash", ignoreCase = true),
    ),
) {

    private var exifJob: Job? = null
    private var exifPreloadJob: Job? = null
    private var exifPreloadMediaId: Long? = null
    private var exifPreloadStarted: Boolean = false
    private var exifEnrichJob: Job? = null
    private var exifEnrichMediaId: Long? = null
    private var exifEnrichCompletedMediaId: Long? = null
    private var exifLocationJob: Job? = null
    private var exifLocationMediaId: Long? = null
    private var exifLocationAttemptedMediaId: Long? = null
    private var motionProbeJob: Job? = null
    private var motionPlaybackJob: Job? = null
    private data class MotionProbeCacheEntry(
        val dateModifiedSeconds: Long,
        val info: MotionPhotoInfo?,
    )
    private val motionProbeCache = object : LinkedHashMap<Long, MotionProbeCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Long, MotionProbeCacheEntry>?,
        ): Boolean = size > MOTION_PROBE_CACHE_MAX_ENTRIES
    }
    private var lastAnchorId: Long = initialMediaId
    // Explicit jump-back target after undoing a trash: the restored item must
    // win over the page the viewer slid to while it was gone, which the
    // plain currentMedia/lastAnchor resolution would otherwise keep.
    private var pendingRestoreTargetId: Long? = null
    // Explicit neighbor target chosen right before trashing/restoring/deleting the
    // active item, so currentState.currentMedia cannot short-circuit it when the list shifts.
    private var pendingAnchorId: Long? = null

    init {
        observeLibrary()
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            val flow = resolveViewerScopeFlow(
                sourceScope = sourceScope,
                mediaRepository = mediaRepository,
                hiddenBucketIds = preferencesRepository.hiddenBucketIds,
                memoryScopeRegistry = memoryScopeRegistry,
            )
            var closeRequestedForEmpty = false
            flow.collect { items ->
                if (items.isEmpty()) {
                    pendingAnchorId = null
                    pendingRestoreTargetId = null
                    motionPlaybackJob?.cancel()
                    motionProbeJob?.cancel()
                    clearExifJobs()
                    if (!closeRequestedForEmpty) {
                        closeRequestedForEmpty = true
                        sendEffect(MediaViewerEffect.CloseViewer)
                    }
                    setState {
                        copy(
                            items = emptyList(),
                            hasLoadedLibrary = true,
                            currentExif = null,
                            isLoadingExif = false,
                            isEnrichingExif = false,
                            isMotionPlaying = false,
                            isMotionLoop = false,
                            motionPreviewFile = null,
                            currentMotionInfo = null,
                            currentMotionMediaId = null,
                        )
                    }
                    return@collect
                }
                closeRequestedForEmpty = false
                val wasLoaded = currentState.hasLoadedLibrary
                val previousIndex = currentState.currentIndex
                val previousMediaId = currentState.currentMedia?.id
                val restoreTargetId = pendingRestoreTargetId
                val anchorTargetId = pendingAnchorId
                val targetId = restoreTargetId ?: anchorTargetId ?: previousMediaId ?: lastAnchorId
                val hitIndex = items.indexOfFirst { it.id == targetId }
                val isInitialTargetResolution = !wasLoaded &&
                    previousMediaId == null &&
                    restoreTargetId == null &&
                    anchorTargetId == null
                if (isInitialTargetResolution && hitIndex < 0) {
                    // The requested photo vanished while the viewer was gone (deleted, hidden, or
                    // permission changed). Close instead of silently rendering another photo that
                    // happens to sit at the fallback index.
                    pendingAnchorId = null
                    pendingRestoreTargetId = null
                    motionPlaybackJob?.cancel()
                    motionProbeJob?.cancel()
                    clearExifJobs()
                    setState { copy(hasLoadedLibrary = true) }
                    sendEffect(MediaViewerEffect.CloseViewer)
                    return@collect
                }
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
                    clearExifJobs()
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
                            isEnrichingExif = false,
                            isMotionPlaying = false,
                            isMotionLoop = false,
                            motionPreviewFile = null,
                            currentMotionInfo = null,
                            currentMotionMediaId = null,
                        )
                    } else {
                        val updatedExif = if (
                            currentExif?.mediaId == resolvedMedia.id &&
                            currentExif.resolvedLocation.isNullOrBlank() &&
                            !resolvedMedia.locationLabel.isNullOrBlank()
                        ) {
                            currentExif.copy(resolvedLocation = resolvedMedia.locationLabel)
                        } else {
                            currentExif
                        }
                        copy(
                            items = items,
                            currentIndex = resolvedIdx,
                            hasLoadedLibrary = true,
                            currentExif = updatedExif,
                        )
                    }
                }
                if (!mediaChanged && !resolvedMedia.locationLabel.isNullOrBlank() &&
                    exifLocationMediaId == resolvedMedia.id
                ) {
                    exifLocationJob?.cancel()
                    exifLocationJob = null
                    exifLocationMediaId = null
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
                val previousItemId = currentState.currentMedia?.id
                val safeIdx = intent.pageIndex.coerceIn(0, (currentState.items.size - 1).coerceAtLeast(0))
                val item = currentState.items.getOrNull(safeIdx)
                if (item?.id != previousItemId) {
                    clearExifJobs()
                }
                if (item != null) {
                    lastAnchorId = item.id
                }
                setState {
                    copy(
                        currentIndex = safeIdx,
                        currentExif = if (currentExif?.mediaId == item?.id) currentExif else null,
                        isLoadingExif = if (item?.id != previousItemId) false else isLoadingExif,
                        isEnrichingExif = if (item?.id != previousItemId) false else isEnrichingExif,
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
                // Only show the in-app confirmation when MANAGE_MEDIA allows silent deletion;
                // otherwise MediaStore.createDeleteRequest already presents the OS prompt.
                if (SystemMediaRequests.canManageMedia(appContext)) {
                    setState { copy(pendingPermanentDeleteItem = item) }
                } else {
                    executeDeleteForeverCurrent(item)
                }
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
                    ) ?: run {
                        pendingRestoreTargetId = null
                        return@launch
                    }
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
                selectNeighborAnchorBeforeRemoval(item.id)
                sendEffect(MediaViewerEffect.ShowTrashUndoSnackbar(listOf(item)))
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

    private fun cachedMotionProbeEntry(item: MediaItem): MotionProbeCacheEntry? {
        val entry = motionProbeCache[item.id] ?: return null
        if (entry.dateModifiedSeconds != item.dateModifiedSeconds) {
            motionProbeCache.remove(item.id)
            return null
        }
        return entry
    }

    private fun publishMotionProbe(item: MediaItem, info: MotionPhotoInfo?) {
        motionProbeCache[item.id] = MotionProbeCacheEntry(item.dateModifiedSeconds, info)
        if (currentState.currentMedia?.id != item.id) return
        val sameMotionOwner = currentState.currentMotionMediaId == item.id
        setState {
            copy(
                currentMotionMediaId = item.id,
                currentMotionInfo = info,
                motionPreviewFile = if (sameMotionOwner) motionPreviewFile else null,
                isMotionPlaying = if (info != null && sameMotionOwner) isMotionPlaying else false,
                isMotionLoop = if (info != null && sameMotionOwner) isMotionLoop else false,
            )
        }
    }

    private fun probeMotionPhotoFor(item: MediaItem) {
        if (item.mediaType != MediaType.IMAGE) return
        val cached = cachedMotionProbeEntry(item)
        if (cached != null) {
            // A finished probe (including a negative result) is reused across page switches and
            // library re-emissions so ordinary JPEGs are not rescanned on every DB update.
            if (currentState.currentMotionMediaId == item.id &&
                currentState.currentMotionInfo == cached.info
            ) {
                return
            }
            publishMotionProbe(item, cached.info)
            return
        }
        if (currentState.currentMotionMediaId == item.id && currentState.currentMotionInfo != null) return
        motionProbeJob?.cancel()
        motionProbeJob = viewModelScope.launch {
            // Fast paging never pays for a page it swipes past, and the heavy scan lands after the
            // page has finished expanding.
            delay(MOTION_PROBE_DEBOUNCE_MS)
            if (currentState.currentMedia?.id != item.id) return@launch
            val info = motionPhotoExtractor.probe(item)
            publishMotionProbe(item, info)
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

    private fun clearExifJobs() {
        exifPreloadJob?.cancel()
        exifPreloadJob = null
        exifPreloadMediaId = null
        exifPreloadStarted = false
        exifJob?.cancel()
        exifJob = null
        exifEnrichJob?.cancel()
        exifEnrichJob = null
        exifEnrichMediaId = null
        exifEnrichCompletedMediaId = null
        exifLocationJob?.cancel()
        exifLocationJob = null
        exifLocationMediaId = null
        exifLocationAttemptedMediaId = null
    }

    /**
     * Warms the current page's metadata after a short settle delay, so opening the EXIF sheet finds
     * a ready value and expands once at its final height instead of growing from the placeholder.
     * Heavy probes (provenance + 64x64 decode) and reverse geocoding run separately afterward so
     * fast swipe-ups never wait behind Coil image decoding or slow/offline geocoders.
     */
    private fun scheduleExifPreload() {
        val item = currentState.currentMedia ?: return
        val existingExif = currentState.currentExif
        if (existingExif?.mediaId == item.id) {
            maybeLaunchExifLocationLookup(item, existingExif.latitude, existingExif.longitude, existingExif.resolvedLocation)
            return
        }
        // Library re-emissions (favorites, location sync, ...) must not restart a warm-up that is
        // already running for this page.
        if (exifPreloadJob?.isActive == true && exifPreloadMediaId == item.id) return

        exifPreloadJob?.cancel()
        exifPreloadMediaId = item.id
        exifPreloadStarted = false
        exifPreloadJob = viewModelScope.launch {
            delay(EXIF_PRELOAD_DEBOUNCE_MS)
            if (currentState.currentMedia?.id != item.id) return@launch
            if (currentState.currentExif?.mediaId == item.id) return@launch
            exifPreloadStarted = true
            try {
                val basic = exifResolver.resolveBasic(item)
                publishBasicExifAndFollowUp(item.id, basic, preserveExisting = true)
            } finally {
                if (exifPreloadMediaId == item.id) {
                    exifPreloadStarted = false
                }
            }
        }
    }

    private fun loadExifForCurrent() {
        val item = currentState.currentMedia ?: return
        val existingExif = currentState.currentExif
        if (existingExif?.mediaId == item.id) {
            if (currentState.isLoadingExif) setState { copy(isLoadingExif = false) }
            maybeLaunchExifLocationLookup(item, existingExif.latitude, existingExif.longitude, existingExif.resolvedLocation)
            return
        }

        // If preload is already executing header resolution for this photo, let it finish instead
        // of cancelling and reopening the same file stream.
        if (exifPreloadJob?.isActive == true && exifPreloadMediaId == item.id && exifPreloadStarted) {
            if (!currentState.isLoadingExif) setState { copy(isLoadingExif = true) }
            return
        }

        // Drop a sleeping debounce preload or stale job and resolve headers right away.
        exifPreloadJob?.cancel()
        exifPreloadJob = null
        exifPreloadMediaId = null
        exifPreloadStarted = false
        exifJob?.cancel()
        exifJob = viewModelScope.launch {
            setState { copy(isLoadingExif = true) }
            val basic = exifResolver.resolveBasic(item)
            publishBasicExifAndFollowUp(item.id, basic, preserveExisting = false)
        }
    }

    private fun publishBasicExifAndFollowUp(
        itemId: Long,
        basic: LocalExifResolver.ExifBasicResolution,
        preserveExisting: Boolean,
    ) {
        val latestItem = currentState.currentMedia ?: return
        if (latestItem.id != itemId) return
        val resolved = basic.metadata
        val patched = if (resolved.resolvedLocation.isNullOrBlank() &&
            !latestItem.locationLabel.isNullOrBlank()
        ) {
            resolved.copy(resolvedLocation = latestItem.locationLabel)
        } else {
            resolved
        }
        val shouldPublish = !preserveExisting || currentState.currentExif?.mediaId != itemId
        if (shouldPublish) {
            setState {
                copy(
                    isLoadingExif = false,
                    isEnrichingExif = exifEnrichCompletedMediaId != itemId,
                    currentExif = patched,
                )
            }
        } else if (currentState.isLoadingExif) {
            setState { copy(isLoadingExif = false) }
        }
        maybeLaunchExifEnrichment(latestItem, basic)
        maybeLaunchExifLocationLookup(latestItem, patched.latitude, patched.longitude, patched.resolvedLocation)
    }

    private fun maybeLaunchExifEnrichment(
        item: MediaItem,
        basic: LocalExifResolver.ExifBasicResolution,
    ) {
        if (exifEnrichCompletedMediaId == item.id) return
        if (exifEnrichMediaId == item.id && exifEnrichJob?.isActive == true) return

        exifEnrichJob?.cancel()
        exifEnrichMediaId = item.id
        exifEnrichJob = viewModelScope.launch {
            val enriched = exifResolver.enrichMetadata(item, basic)
            if (!isActive || exifEnrichMediaId != item.id) return@launch
            exifEnrichCompletedMediaId = item.id
            val latestItem = currentState.currentMedia
            if (latestItem?.id == item.id && currentState.currentExif?.mediaId == item.id) {
                val mergedLocation = currentState.currentExif?.resolvedLocation?.takeIf { it.isNotBlank() }
                    ?: latestItem.locationLabel?.takeIf { it.isNotBlank() }
                    ?: enriched.resolvedLocation
                setState {
                    copy(
                        isEnrichingExif = false,
                        currentExif = enriched.copy(resolvedLocation = mergedLocation),
                    )
                }
            }
        }
    }

    private fun maybeLaunchExifLocationLookup(
        item: MediaItem,
        latitude: Double?,
        longitude: Double?,
        resolvedLocation: String?,
    ) {
        if (latitude == null || longitude == null) return
        if (!resolvedLocation.isNullOrBlank() || !item.locationLabel.isNullOrBlank()) return
        if (exifLocationMediaId == item.id && exifLocationJob?.isActive == true) return
        if (exifLocationAttemptedMediaId == item.id) return

        exifLocationJob?.cancel()
        exifLocationMediaId = item.id
        exifLocationAttemptedMediaId = item.id
        exifLocationJob = viewModelScope.launch {
            val label = MediaViewerHelpers.resolveLocationAndPersist(
                exifResolver = exifResolver,
                mediaRepository = mediaRepository,
                itemId = item.id,
                latitude = latitude,
                longitude = longitude,
            ) ?: return@launch
            if (currentState.currentMedia?.id == item.id &&
                currentState.currentExif?.mediaId == item.id &&
                currentState.currentExif?.resolvedLocation.isNullOrBlank()
            ) {
                setState { copy(currentExif = currentExif?.copy(resolvedLocation = label)) }
            }
        }
    }

    private fun selectNeighborAnchorBeforeRemoval(targetId: Long): Long? {
        val idx = currentState.items.indexOfFirst { it.id == targetId }
        if (idx < 0) return null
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
            if (intent.action == ViewerWriteAction.RESTORE && pendingRestoreTargetId == intent.targetId) {
                pendingRestoreTargetId = null
            }
            return
        }
        viewModelScope.launch {
            val isRemovingTarget = intent.action == ViewerWriteAction.TRASH ||
                intent.action == ViewerWriteAction.DELETE_FOREVER ||
                (intent.action == ViewerWriteAction.RESTORE && currentState.isTrashScope)
            if (isRemovingTarget) {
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

    private companion object {
        const val MOTION_PROBE_CACHE_MAX_ENTRIES = 32
    }
}
