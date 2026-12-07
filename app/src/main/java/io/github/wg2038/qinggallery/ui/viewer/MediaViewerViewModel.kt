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
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<MediaViewerUiState, MediaViewerIntent, MediaViewerEffect>(
    initialState = MediaViewerUiState(
        initialMediaId = initialMediaId,
        isTrashScope = sourceScope == "QUICK_TRASH" || sourceScope.equals("trash", ignoreCase = true),
    ),
) {

    private var exifJob: Job? = null
    private var motionProbeJob: Job? = null
    private var lastAnchorId: Long = initialMediaId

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
            val flow = when {
                sourceScope == "timeline" -> mediaRepository.observeTimelineMedia()
                sourceScope == "all" -> mediaRepository.observeActiveMedia()
                sourceScope == "QUICK_FAVORITES" -> mediaRepository.observeFavoritesMedia()
                sourceScope == "QUICK_TRASH" -> mediaRepository.observeTrashedMedia()
                sourceScope == "QUICK_VIDEOS" -> mediaRepository.observeMediaByType(MediaType.VIDEO)
                sourceScope == "QUICK_SCREENSHOTS" -> mediaRepository.observeScreenshotsMedia()
                sourceScope == "QUICK_GIFS" -> mediaRepository.observeGifsMedia()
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
            flow.collect { items ->
                if (items.isEmpty()) {
                    if (currentState.hasLoadedLibrary) sendEffect(MediaViewerEffect.CloseViewer)
                    setState { copy(items = emptyList(), hasLoadedLibrary = true) }
                    return@collect
                }
                val targetId = currentState.currentMedia?.id ?: lastAnchorId
                val resolvedIdx = items.indexOfFirst { it.id == targetId }
                    .let { idx -> if (idx >= 0) idx else currentState.currentIndex.coerceIn(0, items.lastIndex) }
                lastAnchorId = items[resolvedIdx].id
                setState { copy(items = items, currentIndex = resolvedIdx, hasLoadedLibrary = true) }
                probeMotionPhotoFor(items[resolvedIdx])
                if (currentState.showExifSheet) loadExifForCurrent()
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
                        isMotionPlaying = false,
                        isMotionLoop = false,
                        currentMotionInfo = if (currentMotionMediaId == item?.id) currentMotionInfo else null,
                        motionPreviewFile = if (currentMotionMediaId == item?.id) motionPreviewFile else null,
                    )
                }
                if (item != null) {
                    probeMotionPhotoFor(item)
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
                if (item.mediaType == MediaType.IMAGE && !item.isAnimatedOrGif && !item.isRaw) {
                    setState { copy(showShareSheet = true) }
                } else {
                    sendEffect(MediaViewerEffect.LaunchShareChooser(item, item.contentUri.toUri()))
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
                        val shareItem = if (
                            strip &&
                            uri.lastPathSegment?.endsWith(".jpg", ignoreCase = true) == true &&
                            !item.mimeType.equals("image/jpeg", ignoreCase = true)
                        ) {
                            item.copy(mimeType = "image/jpeg")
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
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavorite(appContext, uris, isFavorite = targetFav)
                        }
                        if (ok) {
                            mediaRepository.applyFavoriteState(listOf(item.id), isFavorite = targetFav)
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createFavoriteIntentSender(
                        context = appContext,
                        uris = uris,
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
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = false)
                        }
                        if (ok) {
                            mediaRepository.applyTrashedState(ids, isTrashed = false)
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = uris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        MediaViewerEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = ViewerWriteAction.RESTORE,
                            targetId = ids.first(),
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
                if (currentState.isMotionPlaying) {
                    setState { copy(isMotionPlaying = false, isMotionLoop = false) }
                }
            }

            MediaViewerIntent.ExportMotionVideoClicked -> exportMotionAsset(extractStillOnly = false)
            MediaViewerIntent.ExtractStillFrameClicked -> exportMotionAsset(extractStillOnly = true)

            MediaViewerIntent.MoveCurrentToVaultClicked -> startMoveCurrentToVault()
            is MediaViewerIntent.PinConfiguredForVault -> {
                setState { copy(showPinSetupForVault = false) }
                viewModelScope.launch {
                    if (vaultMoveCoordinator.saveNewPin(intent.pin)) startMoveCurrentToVault()
                }
            }
            MediaViewerIntent.DismissVaultPinSetup -> setState { copy(showPinSetupForVault = false) }
            is MediaViewerIntent.VaultMoveCompleted -> {
                viewModelScope.launch {
                    val moved = vaultMoveCoordinator.finishMove(intent.pending, intent.approved)
                    if (moved > 0) {
                        sendEffect(MediaViewerEffect.ShowMessage(R.plurals.vault_moved_in_msg, moved, isPlural = true))
                    } else {
                        sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_system_action_cancelled))
                    }
                }
            }

            is MediaViewerIntent.CopyTextClicked -> {
                sendEffect(MediaViewerEffect.CopyToClipboard("QingGallery", intent.text))
                sendEffect(MediaViewerEffect.ShowMessage(R.string.exif_copied_message))
            }

            is MediaViewerIntent.CopyExifSummaryClicked -> {
                val summary = MediaViewerHelpers.formatSummaryForClipboard(intent.metadata)
                sendEffect(MediaViewerEffect.CopyToClipboard("ExifDetails", summary))
                sendEffect(MediaViewerEffect.ShowMessage(R.string.exif_copied_message))
            }

            is MediaViewerIntent.SystemWriteCompleted -> {
                handleSystemWriteResult(intent)
            }
        }
    }

    private fun executeTrashCurrent(item: MediaItem) {
        viewModelScope.launch {
            if (SystemMediaRequests.canManageMedia(appContext)) {
                val ok = withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrash(
                        context = appContext,
                        uris = listOf(item.contentUri.toUri()),
                        isTrashed = true,
                    )
                }
                if (ok) {
                    val idx = currentState.items.indexOfFirst { it.id == item.id }
                    val nextAnchor = currentState.items.getOrNull(idx + 1)
                        ?: currentState.items.getOrNull(idx - 1)
                    if (nextAnchor != null) lastAnchorId = nextAnchor.id
                    if (nextAnchor == null) {
                        sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_moved_to_trash))
                    } else {
                        sendEffect(MediaViewerEffect.ShowTrashUndoSnackbar(listOf(item)))
                    }
                    mediaRepository.applyTrashedState(listOf(item.id), isTrashed = true)
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    return@launch
                }
            }
            launchSystemTrashRequest(item)
        }
    }

    private fun executeRestoreCurrent(item: MediaItem) {
        viewModelScope.launch {
            if (SystemMediaRequests.canManageMedia(appContext)) {
                val ok = withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrash(
                        context = appContext,
                        uris = listOf(item.contentUri.toUri()),
                        isTrashed = false,
                    )
                }
                if (ok) {
                    val idx = currentState.items.indexOfFirst { it.id == item.id }
                    val nextAnchor = currentState.items.getOrNull(idx + 1)
                        ?: currentState.items.getOrNull(idx - 1)
                    if (nextAnchor != null) lastAnchorId = nextAnchor.id
                    sendEffect(MediaViewerEffect.ShowMessage(R.plurals.msg_restored_confirmed, 1, isPlural = true))
                    mediaRepository.applyTrashedState(listOf(item.id), isTrashed = false)
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    return@launch
                }
            }
            val sender = SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = listOf(item.contentUri.toUri()),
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
            if (SystemMediaRequests.canManageMedia(appContext)) {
                val ok = withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectDelete(
                        context = appContext,
                        uris = listOf(item.contentUri.toUri()),
                    )
                }
                if (ok) {
                    val idx = currentState.items.indexOfFirst { it.id == item.id }
                    val nextAnchor = currentState.items.getOrNull(idx + 1)
                        ?: currentState.items.getOrNull(idx - 1)
                    if (nextAnchor != null) lastAnchorId = nextAnchor.id
                    sendEffect(MediaViewerEffect.ShowMessage(R.plurals.msg_deleted_forever_confirmed, 1, isPlural = true))
                    mediaRepository.removeDeletedIds(listOf(item.id))
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    return@launch
                }
            }
            val sender = SystemMediaRequests.createDeleteIntentSender(
                context = appContext,
                uris = listOf(item.contentUri.toUri()),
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

    private fun startMoveCurrentToVault() {
        val item = currentState.currentMedia ?: return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(listOf(item))) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(MediaViewerEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.CompletedDirectly -> sendEffect(
                    MediaViewerEffect.ShowMessage(R.plurals.vault_moved_in_msg, res.movedCount, isPlural = true),
                )
                is VaultMovePrepResult.Ready -> sendEffect(
                    MediaViewerEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
        }
    }

    private fun exportMotionAsset(extractStillOnly: Boolean) {
        val item = currentState.currentMedia ?: return
        val info = currentState.currentMotionInfo ?: return
        viewModelScope.launch {
            val msgRes = MediaViewerHelpers.exportMotionAsset(
                extractor = motionPhotoExtractor,
                mediaRepository = mediaRepository,
                item = item,
                info = info,
                extractStillOnly = extractStillOnly,
            )
            sendEffect(MediaViewerEffect.ShowMessage(msgRes))
        }
    }

    private fun probeMotionPhotoFor(item: MediaItem) {
        if (item.mediaType != MediaType.IMAGE) return
        if (currentState.currentMotionMediaId == item.id && currentState.currentMotionInfo != null) return
        motionProbeJob?.cancel()
        motionProbeJob = viewModelScope.launch {
            val info = motionPhotoExtractor.probe(item)
            if (currentState.currentMedia?.id == item.id) {
                setState { copy(currentMotionMediaId = item.id, currentMotionInfo = info, motionPreviewFile = null) }
            }
        }
    }

    private fun startMotionPlayback(loop: Boolean) {
        val item = currentState.currentMedia ?: return
        val info = currentState.currentMotionInfo ?: return
        val existing = currentState.motionPreviewFile
        if (existing != null && existing.exists()) {
            setState { copy(isMotionPlaying = true, isMotionLoop = loop) }
            return
        }
        viewModelScope.launch {
            val preview = motionPhotoExtractor.extractPreviewVideoFile(item, info) ?: return@launch
            if (currentState.currentMedia?.id == item.id) {
                setState { copy(motionPreviewFile = preview, isMotionPlaying = true, isMotionLoop = loop) }
            }
        }
    }

    private fun loadExifForCurrent() {
        val item = currentState.currentMedia ?: return
        if (currentState.currentExif?.mediaId == item.id) return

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

    private fun handleSystemWriteResult(intent: MediaViewerIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_system_action_cancelled))
            return
        }
        viewModelScope.launch {
            val nextAnchorId = MediaViewerHelpers.applySystemWriteResult(
                action = intent.action,
                targetId = intent.targetId,
                currentItems = currentState.items,
                mediaRepository = mediaRepository,
                onEmitEffect = ::sendEffect,
            )
            if (nextAnchorId != null) lastAnchorId = nextAnchorId
        }
    }
}
