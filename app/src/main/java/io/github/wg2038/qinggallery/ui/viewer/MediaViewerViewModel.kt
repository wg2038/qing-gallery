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
import io.github.wg2038.qinggallery.domain.repository.CustomAlbumRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * MVI ViewModel managing fullscreen media paging, Motion Photos, privacy-stripped sharing,
 * embedded video mute preference, lazy EXIF/Geocoder inspection, and native MediaStore requests.
 */
class MediaViewerViewModel(
    private val initialMediaId: Long,
    private val sourceScope: String = "timeline",
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val customAlbumRepository: CustomAlbumRepository,
    private val preferencesRepository: PreferencesRepository,
    private val exifResolver: LocalExifResolver,
    private val motionPhotoExtractor: MotionPhotoExtractor,
    private val vaultMoveCoordinator: VaultMoveCoordinator,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<MediaViewerUiState, MediaViewerIntent, MediaViewerEffect>(
    initialState = MediaViewerUiState(
        initialMediaId = initialMediaId,
        isCustomAlbumScope = sourceScope.startsWith("custom_"),
    ),
) {

    private var exifJob: Job? = null
    private var motionProbeJob: Job? = null
    private var lastAnchorId: Long = initialMediaId
    private val customAlbumId: Long? = sourceScope.removePrefix("custom_").toLongOrNull()
        ?.takeIf { sourceScope.startsWith("custom_") }

    init {
        loadPreferences()
        observeLibrary()
        observeCustomAlbums()
    }

    private fun observeCustomAlbums() {
        viewModelScope.launch {
            customAlbumRepository.observeCustomAlbums().collect { albums ->
                setState { copy(customAlbums = albums) }
            }
        }
    }

    private fun loadPreferences() {
        viewModelScope.launch {
            val defaultMuted = preferencesRepository.videoDefaultMuted.first()
            val autoPlay = preferencesRepository.videoAutoPlay.first()
            val stripExif = preferencesRepository.stripExifOnShare.first()
            setState { copy(isMuted = defaultMuted, autoPlayVideo = autoPlay, stripExifOnShare = stripExif) }
        }
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            val flow = when {
                customAlbumId != null -> customAlbumRepository.observeAlbumMedia(customAlbumId)
                sourceScope == "timeline" -> mediaRepository.observeTimelineMedia()
                else -> mediaRepository.observeAllIndexedMedia().map { all -> filterByScope(all, sourceScope) }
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
                    sendEffect(MediaViewerEffect.LaunchShareChooser(item, uri))
                }
            }

            MediaViewerIntent.CloseShareSheet -> setState { copy(showShareSheet = false) }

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

            MediaViewerIntent.CopyImageClicked -> {
                val item = currentState.currentMedia ?: return
                sendEffect(MediaViewerEffect.CopyImageToClipboard(item))
            }

            MediaViewerIntent.PrintImageClicked -> {
                val item = currentState.currentMedia ?: return
                sendEffect(MediaViewerEffect.PrintImage(item))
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

            MediaViewerIntent.OpenAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = true) }
            MediaViewerIntent.CloseAddToAlbumSheet -> setState { copy(showAddToAlbumSheet = false) }

            is MediaViewerIntent.AddCurrentToAlbum -> {
                val item = currentState.currentMedia ?: return
                setState { copy(showAddToAlbumSheet = false) }
                viewModelScope.launch {
                    customAlbumRepository.addMediaToAlbum(intent.albumId, listOf(item.id))
                    sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_added_to_album, 1))
                }
            }

            is MediaViewerIntent.CreateAlbumAndAddCurrent -> {
                val item = currentState.currentMedia ?: return
                setState { copy(showAddToAlbumSheet = false) }
                viewModelScope.launch {
                    customAlbumRepository.createAlbum(
                        name = intent.name,
                        initialMediaIds = listOf(item.id),
                    )
                    sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_added_to_album, 1))
                }
            }

            MediaViewerIntent.RemoveFromCurrentAlbumClicked -> {
                val albumId = customAlbumId ?: return
                val item = currentState.currentMedia ?: return
                viewModelScope.launch {
                    customAlbumRepository.removeMediaFromAlbum(albumId, listOf(item.id))
                    sendEffect(MediaViewerEffect.ShowMessage(R.string.msg_removed_from_album, 1))
                }
            }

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
                        sendEffect(MediaViewerEffect.ShowMessage(R.string.vault_moved_in_msg, moved))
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

    private fun startMoveCurrentToVault() {
        val item = currentState.currentMedia ?: return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(listOf(item))) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(MediaViewerEffect.ShowMessage(R.string.viewer_action_failed))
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

    private fun filterByScope(allItems: List<MediaItem>, scope: String): List<MediaItem> =
        MediaViewerHelpers.filterByScope(allItems, scope)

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
            val (nextAnchorId, effect) = MediaViewerHelpers.applySystemWriteResult(
                action = intent.action,
                targetId = intent.targetId,
                currentItems = currentState.items,
                mediaRepository = mediaRepository,
            )
            if (nextAnchorId != null) lastAnchorId = nextAnchorId
            if (effect != null) sendEffect(effect)
        }
    }
}
