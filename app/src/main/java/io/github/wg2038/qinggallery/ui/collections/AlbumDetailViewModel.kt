package io.github.wg2038.qinggallery.ui.collections

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel backing [AlbumDetailScreen] for device folders, smart collections,
 * and Android system Trash.
 */
class AlbumDetailViewModel(
    private val target: CollectionTarget,
    private val bucketId: Long,
    private val initialTitle: String,
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val dispatchers: DispatcherProvider,
    private val placeKey: String = "",
    private val groupingUseCase: TimelineGroupingUseCase = TimelineGroupingUseCase(),
) : MviViewModel<AlbumDetailUiState, AlbumDetailIntent, AlbumDetailEffect>(
    initialState = AlbumDetailUiState(
        title = initialTitle,
        isTrash = target == CollectionTarget.QUICK_TRASH,
    ),
) {

    private data class LocaleFormatterSpec(
        val todayLabel: String,
        val yesterdayLabel: String,
        val locale: Locale,
    )

    private val localeFormatterSpec = MutableStateFlow(readLocaleFormatterSpec())
    private var shareJob: Job? = null
    private val pendingSystemWriteQueue = ArrayDeque<PendingSystemWriteBatch>()

    private data class PendingSystemWriteBatch(
        val action: DetailWriteAction,
        val uris: List<Uri>,
        val targetIds: List<Long>,
    )

    init {
        observeCollectionItems()
    }

    private fun readLocaleFormatterSpec(): LocaleFormatterSpec {
        val locales = appContext.resources.configuration.locales
        return LocaleFormatterSpec(
            todayLabel = appContext.getString(R.string.timeline_today),
            yesterdayLabel = appContext.getString(R.string.timeline_yesterday),
            locale = if (locales.isEmpty) Locale.getDefault() else locales[0],
        )
    }

    private fun observeCollectionItems() {
        viewModelScope.launch {
            // Locale changes and item updates are combined into one pipeline so the formatter and
            // fast-scroll sections are produced from a single immutable snapshot on one worker.
            combine(
                observeTargetFlow(),
                localeFormatterSpec,
            ) { items, formatterSpec ->
                val formatter = DefaultTimelineDateFormatter(
                    todayLabel = formatterSpec.todayLabel,
                    yesterdayLabel = formatterSpec.yesterdayLabel,
                    locale = formatterSpec.locale,
                )
                items to groupingUseCase.buildFastScrollSections(
                    items = items,
                    formatter = formatter,
                )
            }
                // Room already emits `effectiveDateMillis DESC, id DESC`; only derive
                // the fast-scroll anchors so the grid never re-sorts on the main thread.
                .flowOn(dispatchers.default)
                .collect { (items, sections) ->
                    val validIds = items.asSequence().map { it.id }.toHashSet()
                    setState {
                        val resolvedTitle = if (target == CollectionTarget.BUCKET && items.isNotEmpty()) {
                            items.first().bucketName
                        } else {
                            title
                        }
                        copy(
                            title = resolvedTitle,
                            items = items,
                            fastScrollSections = sections,
                            selectedIds = selectedIds.intersect(validIds),
                            isSelectionActive = if (items.isEmpty()) false else isSelectionActive,
                        )
                    }
                }
        }
    }

    private fun observeTargetFlow(): Flow<List<MediaItem>> = when (target) {
        CollectionTarget.QUICK_FAVORITES -> mediaRepository.observeFavoritesMedia()
        CollectionTarget.QUICK_TRASH -> mediaRepository.observeTrashedMedia()
        CollectionTarget.QUICK_VIDEOS -> mediaRepository.observeMediaByType(MediaType.VIDEO)
        CollectionTarget.QUICK_SCREENSHOTS -> mediaRepository.observeScreenshotsMedia()
        CollectionTarget.QUICK_GIFS -> mediaRepository.observeGifsMedia()
        CollectionTarget.QUICK_DOWNLOADS -> mediaRepository.observeDownloadsMedia()
        CollectionTarget.PLACE -> mediaRepository.observeGeotaggedMedia().map { items ->
            LocationClusterUseCase.filterByPlaceKey(items, placeKey)
        }
        CollectionTarget.BUCKET -> mediaRepository.observeMediaByBucket(bucketId)
    }

    override fun onIntent(intent: AlbumDetailIntent) {
        when (intent) {
            is AlbumDetailIntent.RefreshDateFormatter -> {
                val next = LocaleFormatterSpec(
                    todayLabel = intent.todayLabel,
                    yesterdayLabel = intent.yesterdayLabel,
                    locale = intent.locale,
                )
                if (next == localeFormatterSpec.value) return
                // The combine pipeline rebuilds fast-scroll sections with the new formatter.
                localeFormatterSpec.value = next
            }

            is AlbumDetailIntent.ItemTapped -> {
                if (currentState.isSelectionMode) {
                    toggleId(intent.media.id)
                } else {
                    sendEffect(AlbumDetailEffect.OpenViewer(intent.media.id))
                }
            }

            is AlbumDetailIntent.ToggleSelection -> toggleId(intent.mediaId)

            AlbumDetailIntent.EnterSelectionModeClicked -> {
                if (currentState.items.isNotEmpty()) {
                    setState { copy(isSelectionActive = true) }
                }
            }

            AlbumDetailIntent.SelectAllClicked -> {
                val allIds = currentState.items.map { it.id }.toSet()
                setState {
                    val next = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
                    copy(selectedIds = next)
                }
            }

            AlbumDetailIntent.ClearSelectionClicked -> {
                setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
            }

            AlbumDetailIntent.ShareSelectedClicked -> {
                if (shareJob?.isActive == true) return
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    if (selected.size > SystemMediaRequests.MAX_SHARE_BATCH_SIZE) {
                        sendEffect(AlbumDetailEffect.ShowMessage(R.string.share_prepare_failed))
                        return
                    }
                    shareJob = viewModelScope.launch {
                        val stripExif = preferencesRepository.stripExifOnShare.first()
                        val prepared = ExifStripper.prepareShareSelection(
                            context = appContext,
                            items = selected,
                            stripExifOnShare = stripExif,
                            dispatchers = dispatchers,
                        )
                        if (prepared.items.isNotEmpty()) {
                            sendEffect(
                                AlbumDetailEffect.LaunchShareChooser(
                                    items = prepared.items,
                                    uris = prepared.uris,
                                ),
                            )
                        } else {
                            sendEffect(AlbumDetailEffect.ShowMessage(R.string.share_prepare_failed))
                        }
                    }
                }
            }

            AlbumDetailIntent.FavoriteSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val targetFav = !selected.all { it.isFavorite }
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
                viewModelScope.launch {
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavoriteFailedUris(appContext, uris, isFavorite = targetFav)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.applyFavoriteState(ids, isFavorite = targetFav)
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedUriSet = failedUris.toHashSet()
                    val failedPairs = ids.indices
                        .filter { uris[it] in failedUriSet }
                        .map { uris[it] to ids[it] }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyFavoriteState(succeededIds, isFavorite = targetFav)
                    }
                    enqueueAndLaunchSystemWrite(
                        action = if (targetFav) DetailWriteAction.FAVORITE else DetailWriteAction.UNFAVORITE,
                        uris = failedPairs.map { it.first },
                        ids = failedPairs.map { it.second },
                    )
                }
            }

            AlbumDetailIntent.TrashSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    executeTrash(selected)
                }
            }

            is AlbumDetailIntent.UndoTrash -> {
                val items = intent.items
                if (items.isEmpty()) return
                val uris = items.map { it.contentUri.toUri() }
                val ids = items.map { it.id }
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
                    val failedUriSet = failedUris.toHashSet()
                    val failedPairs = ids.indices
                        .filter { uris[it] in failedUriSet }
                        .map { uris[it] to ids[it] }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                    }
                    enqueueAndLaunchSystemWrite(
                        action = DetailWriteAction.RESTORE,
                        uris = failedPairs.map { it.first },
                        ids = failedPairs.map { it.second },
                    )
                }
            }

            AlbumDetailIntent.RestoreSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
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
                        setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedUriSet = failedUris.toHashSet()
                    val failedPairs = ids.indices
                        .filter { uris[it] in failedUriSet }
                        .map { uris[it] to ids[it] }
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.applyTrashedState(succeededIds, isTrashed = false)
                    }
                    enqueueAndLaunchSystemWrite(
                        action = DetailWriteAction.RESTORE,
                        uris = failedPairs.map { it.first },
                        ids = failedPairs.map { it.second },
                    )
                }
            }

            AlbumDetailIntent.DeleteSelectedForeverClicked -> {
                launchPermanentDelete(selectedItems())
            }

            AlbumDetailIntent.EmptyTrashClicked -> {
                launchPermanentDelete(currentState.items)
            }

            AlbumDetailIntent.ConfirmPermanentDelete -> {
                val items = currentState.pendingPermanentDeleteItems
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
                if (items.isEmpty()) return
                val uris = items.map { it.contentUri.toUri() }
                val ids = items.map { it.id }
                viewModelScope.launch {
                    val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                        withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectDeleteFailedUris(appContext, uris)
                        }
                    } else {
                        uris
                    }
                    if (failedUris.isEmpty()) {
                        mediaRepository.removeDeletedIds(ids)
                        setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                        mediaRepository.syncWithMediaStore(forceFullScan = false)
                        return@launch
                    }
                    val failedUriSet = failedUris.toHashSet()
                    val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
                    if (succeededIds.isNotEmpty()) {
                        mediaRepository.removeDeletedIds(succeededIds)
                    }
                    launchSystemDeleteRequest(items.filterIndexed { index, _ -> uris[index] in failedUriSet })
                }
            }

            AlbumDetailIntent.DismissPermanentDeleteDialog -> {
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
            }

            is AlbumDetailIntent.SystemWriteCompleted -> handleWriteCompleted(intent)
        }
    }

    private fun executeTrash(items: List<MediaItem>) {
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        viewModelScope.launch {
            val failedUris = if (SystemMediaRequests.canManageMedia(appContext)) {
                withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrashFailedUris(appContext, uris, isTrashed = true)
                }
            } else {
                uris
            }
            if (failedUris.isEmpty()) {
                mediaRepository.applyTrashedState(ids, isTrashed = true)
                setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(items))
                return@launch
            }
            val failedUriSet = failedUris.toHashSet()
            val succeededIds = ids.filterIndexed { index, _ -> uris[index] !in failedUriSet }
            if (succeededIds.isNotEmpty()) {
                mediaRepository.applyTrashedState(succeededIds, isTrashed = true)
            }
            launchSystemTrashRequest(items.filterIndexed { index, _ -> uris[index] in failedUriSet })
        }
    }

    private fun launchSystemTrashRequest(items: List<MediaItem>) {
        enqueueAndLaunchSystemWrite(
            action = DetailWriteAction.TRASH,
            uris = items.map { it.contentUri.toUri() },
            ids = items.map { it.id },
        )
    }

    private fun launchPermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty()) return
        setState { copy(pendingPermanentDeleteItems = items) }
    }

    private fun launchSystemDeleteRequest(items: List<MediaItem>) {
        enqueueAndLaunchSystemWrite(
            action = DetailWriteAction.DELETE_FOREVER,
            uris = items.map { it.contentUri.toUri() },
            ids = items.map { it.id },
        )
    }

    private fun enqueueAndLaunchSystemWrite(
        action: DetailWriteAction,
        uris: List<Uri>,
        ids: List<Long>,
    ) {
        pendingSystemWriteQueue.clear()
        val pairCount = minOf(uris.size, ids.size)
        if (pairCount == 0) return
        val batchSize = SystemMediaRequests.MAX_SYSTEM_WRITE_BATCH_SIZE
        var offset = 0
        while (offset < pairCount) {
            val end = minOf(offset + batchSize, pairCount)
            pendingSystemWriteQueue.addLast(
                PendingSystemWriteBatch(
                    action = action,
                    uris = uris.subList(offset, end).toList(),
                    targetIds = ids.subList(offset, end).toList(),
                ),
            )
            offset = end
        }
        launchNextQueuedSystemWrite()
    }

    private fun launchNextQueuedSystemWrite(): Boolean {
        val next = pendingSystemWriteQueue.removeFirstOrNull() ?: return false
        val sender = when (next.action) {
            DetailWriteAction.FAVORITE -> SystemMediaRequests.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = true,
            )

            DetailWriteAction.UNFAVORITE -> SystemMediaRequests.createFavoriteIntentSender(
                context = appContext,
                uris = next.uris,
                isFavorite = false,
            )

            DetailWriteAction.TRASH -> SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = true,
            )

            DetailWriteAction.RESTORE -> SystemMediaRequests.createTrashIntentSender(
                context = appContext,
                uris = next.uris,
                isTrashed = false,
            )

            DetailWriteAction.DELETE_FOREVER -> SystemMediaRequests.createDeleteIntentSender(
                context = appContext,
                uris = next.uris,
            )
        }
        if (sender == null) {
            pendingSystemWriteQueue.clear()
            sendEffect(AlbumDetailEffect.ShowMessage(R.string.viewer_action_failed))
            return false
        }
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = next.action,
                targetIds = next.targetIds,
            ),
        )
        return true
    }

    private fun handleWriteCompleted(intent: AlbumDetailIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            pendingSystemWriteQueue.clear()
            return
        }
        viewModelScope.launch {
            val hasNextBatch = pendingSystemWriteQueue.firstOrNull()?.action == intent.action
            when (intent.action) {
                DetailWriteAction.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                }

                DetailWriteAction.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                }

                DetailWriteAction.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState {
                        if (hasNextBatch) {
                            copy(selectedIds = selectedIds - intent.targetIds.toSet())
                        } else {
                            copy(isSelectionActive = false, selectedIds = emptySet())
                        }
                    }
                }

                DetailWriteAction.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                    setState {
                        if (hasNextBatch) {
                            copy(selectedIds = selectedIds - intent.targetIds.toSet())
                        } else {
                            copy(isSelectionActive = false, selectedIds = emptySet())
                        }
                    }
                }

                DetailWriteAction.DELETE_FOREVER -> {
                    mediaRepository.removeDeletedIds(intent.targetIds)
                    setState {
                        if (hasNextBatch) {
                            copy(selectedIds = selectedIds - intent.targetIds.toSet())
                        } else {
                            copy(isSelectionActive = false, selectedIds = emptySet())
                        }
                    }
                }
            }
            if (hasNextBatch) {
                if (!launchNextQueuedSystemWrite()) {
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                }
            } else {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
            }
        }
    }

    private fun toggleId(mediaId: Long) = setState {
        copy(selectedIds = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId)
    }

    private fun selectedItems(): List<MediaItem> =
        if (currentState.selectedIds.isEmpty()) emptyList() else currentState.items.filter { it.id in currentState.selectedIds }
}
