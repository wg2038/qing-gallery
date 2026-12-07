package io.github.wg2038.qinggallery.ui.collections

import android.content.Context
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.mediastore.SystemMediaRequests
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.DefaultTimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.FastScrollSection
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.TimelineDateFormatter
import io.github.wg2038.qinggallery.domain.usecase.TimelineGroupingUseCase
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.vault.VaultMovePrepResult
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val vaultMoveCoordinator: VaultMoveCoordinator,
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
    private var cachedFormatterSpec: LocaleFormatterSpec? = null
    private var cachedFormatter: TimelineDateFormatter? = null
    private var latestItems: List<MediaItem> = emptyList()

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

    /**
     * Fast-scroll bubbles are cached per locale: the destination is no longer recreated on a locale
     * change, so a formatter kept from construction would keep printing the previous language.
     */
    private fun formatterFor(spec: LocaleFormatterSpec): TimelineDateFormatter {
        val cached = cachedFormatter
        if (cached != null && cachedFormatterSpec == spec) return cached
        return DefaultTimelineDateFormatter(
            todayLabel = spec.todayLabel,
            yesterdayLabel = spec.yesterdayLabel,
            locale = spec.locale,
        ).also {
            cachedFormatter = it
            cachedFormatterSpec = spec
        }
    }

    private fun observeCollectionItems() {
        viewModelScope.launch {
            observeTargetFlow()
                // Room already emits `effectiveDateMillis DESC, id DESC`; only derive
                // the fast-scroll anchors so the grid never re-sorts on the main thread.
                .map { items -> items to buildFastScrollSections(items) }
                .flowOn(dispatchers.default)
                .collect { (items, sections) ->
                    latestItems = items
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

    private fun buildFastScrollSections(items: List<MediaItem>): List<FastScrollSection> =
        groupingUseCase.buildFastScrollSections(
            items = items,
            formatter = formatterFor(localeFormatterSpec.value),
        )

    private fun observeTargetFlow(): Flow<List<MediaItem>> = when (target) {
        CollectionTarget.QUICK_FAVORITES -> mediaRepository.observeFavoritesMedia()
        CollectionTarget.QUICK_TRASH -> mediaRepository.observeTrashedMedia()
        CollectionTarget.QUICK_VIDEOS -> mediaRepository.observeMediaByType(MediaType.VIDEO)
        CollectionTarget.QUICK_SCREENSHOTS -> mediaRepository.observeScreenshotsMedia()
        CollectionTarget.QUICK_GIFS -> mediaRepository.observeGifsMedia()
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
                localeFormatterSpec.value = next
                if (latestItems.isNotEmpty()) {
                    val items = latestItems
                    viewModelScope.launch {
                        val sections = withContext(dispatchers.default) {
                            buildFastScrollSections(items)
                        }
                        setState { copy(fastScrollSections = sections) }
                    }
                }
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
                val selected = selectedItems()
                if (selected.isNotEmpty()) {
                    sendEffect(AlbumDetailEffect.LaunchShareChooser(selected))
                }
            }

            AlbumDetailIntent.FavoriteSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val targetFav = !selected.all { it.isFavorite }
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectFavorite(appContext, uris, isFavorite = targetFav)
                        }
                        if (ok) {
                            mediaRepository.applyFavoriteState(ids, isFavorite = targetFav)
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
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = if (targetFav) DetailWriteAction.FAVORITE else DetailWriteAction.UNFAVORITE,
                            targetIds = ids,
                        ),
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
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = DetailWriteAction.RESTORE,
                            targetIds = ids,
                        ),
                    )
                }
            }

            AlbumDetailIntent.RestoreSelectedClicked -> {
                val selected = selectedItems()
                if (selected.isEmpty()) return
                val uris = selected.map { it.contentUri.toUri() }
                val ids = selected.map { it.id }
                viewModelScope.launch {
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = false)
                        }
                        if (ok) {
                            mediaRepository.applyTrashedState(ids, isTrashed = false)
                            setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.msg_restored_confirmed, ids.size, isPlural = true))
                            return@launch
                        }
                    }
                    val sender = SystemMediaRequests.createTrashIntentSender(
                        context = appContext,
                        uris = uris,
                        isTrashed = false,
                    ) ?: return@launch
                    sendEffect(
                        AlbumDetailEffect.LaunchSystemIntentSender(
                            intentSender = sender,
                            action = DetailWriteAction.RESTORE,
                            targetIds = ids,
                        ),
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
                    if (SystemMediaRequests.canManageMedia(appContext)) {
                        val ok = withContext(dispatchers.io) {
                            SystemMediaRequests.tryDirectDelete(appContext, uris)
                        }
                        if (ok) {
                            mediaRepository.removeDeletedIds(ids)
                            setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                            mediaRepository.syncWithMediaStore(forceFullScan = false)
                            sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.msg_deleted_forever_confirmed, ids.size, isPlural = true))
                            return@launch
                        }
                    }
                    launchSystemDeleteRequest(items)
                }
            }

            AlbumDetailIntent.DismissPermanentDeleteDialog -> {
                setState { copy(pendingPermanentDeleteItems = emptyList()) }
            }

            AlbumDetailIntent.MoveSelectedToVaultClicked -> startMoveSelectedToVault()

            is AlbumDetailIntent.PinConfiguredForVault -> {
                setState { copy(showPinSetupForVault = false) }
                viewModelScope.launch {
                    if (vaultMoveCoordinator.saveNewPin(intent.pin)) {
                        startMoveSelectedToVault()
                    }
                }
            }

            AlbumDetailIntent.DismissVaultPinSetup -> setState { copy(showPinSetupForVault = false) }

            is AlbumDetailIntent.VaultMoveCompleted -> {
                viewModelScope.launch {
                    val moved = vaultMoveCoordinator.finishMove(intent.pending, intent.approved)
                    if (moved > 0) {
                        setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                        sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.vault_moved_in_msg, moved, isPlural = true))
                    } else {
                        sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_system_action_cancelled))
                    }
                }
            }

            is AlbumDetailIntent.SystemWriteCompleted -> handleWriteCompleted(intent)
        }
    }

    private fun executeTrash(items: List<MediaItem>) {
        val uris = items.map { it.contentUri.toUri() }
        val ids = items.map { it.id }
        viewModelScope.launch {
            if (SystemMediaRequests.canManageMedia(appContext)) {
                val ok = withContext(dispatchers.io) {
                    SystemMediaRequests.tryDirectTrash(appContext, uris, isTrashed = true)
                }
                if (ok) {
                    mediaRepository.applyTrashedState(ids, isTrashed = true)
                    setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    mediaRepository.syncWithMediaStore(forceFullScan = false)
                    sendEffect(AlbumDetailEffect.ShowTrashUndoSnackbar(items))
                    return@launch
                }
            }
            launchSystemTrashRequest(items)
        }
    }

    private fun launchSystemTrashRequest(items: List<MediaItem>) {
        val sender = SystemMediaRequests.createTrashIntentSender(
            context = appContext,
            uris = items.map { it.contentUri.toUri() },
            isTrashed = true,
        ) ?: return
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = DetailWriteAction.TRASH,
                targetIds = items.map { it.id },
            ),
        )
    }

    private fun startMoveSelectedToVault() {
        val selected = selectedItems()
        if (selected.isEmpty()) return
        viewModelScope.launch {
            when (val res = vaultMoveCoordinator.prepareMove(selected)) {
                VaultMovePrepResult.NeedsPinSetup -> setState { copy(showPinSetupForVault = true) }
                VaultMovePrepResult.Failed -> sendEffect(AlbumDetailEffect.ShowMessage(R.string.viewer_action_failed))
                is VaultMovePrepResult.CompletedDirectly -> {
                    setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.vault_moved_in_msg, res.movedCount, isPlural = true))
                }
                is VaultMovePrepResult.Ready -> sendEffect(
                    AlbumDetailEffect.LaunchVaultDeleteIntentSender(res.intentSender, res.pending),
                )
            }
        }
    }

    private fun launchPermanentDelete(items: List<MediaItem>) {
        if (items.isEmpty()) return
        setState { copy(pendingPermanentDeleteItems = items) }
    }

    private fun launchSystemDeleteRequest(items: List<MediaItem>) {
        val sender = SystemMediaRequests.createDeleteIntentSender(
            context = appContext,
            uris = items.map { it.contentUri.toUri() },
        ) ?: return
        sendEffect(
            AlbumDetailEffect.LaunchSystemIntentSender(
                intentSender = sender,
                action = DetailWriteAction.DELETE_FOREVER,
                targetIds = items.map { it.id },
            ),
        )
    }

    private fun handleWriteCompleted(intent: AlbumDetailIntent.SystemWriteCompleted) {
        if (!intent.approved) {
            sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_system_action_cancelled))
            return
        }
        viewModelScope.launch {
            when (intent.action) {
                DetailWriteAction.FAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = true)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                DetailWriteAction.UNFAVORITE -> {
                    mediaRepository.applyFavoriteState(intent.targetIds, isFavorite = false)
                    sendEffect(AlbumDetailEffect.ShowMessage(R.string.msg_favorite_confirmed))
                }

                DetailWriteAction.TRASH -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = true)
                    setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.msg_trash_confirmed, intent.targetIds.size, isPlural = true))
                }

                DetailWriteAction.RESTORE -> {
                    mediaRepository.applyTrashedState(intent.targetIds, isTrashed = false)
                    setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.msg_restored_confirmed, intent.targetIds.size, isPlural = true))
                }

                DetailWriteAction.DELETE_FOREVER -> {
                    mediaRepository.removeDeletedIds(intent.targetIds)
                    setState { copy(isSelectionActive = false, selectedIds = emptySet()) }
                    sendEffect(AlbumDetailEffect.ShowMessage(R.plurals.msg_deleted_forever_confirmed, intent.targetIds.size, isPlural = true))
                }
            }
            mediaRepository.syncWithMediaStore(forceFullScan = false)
        }
    }

    private fun toggleId(mediaId: Long) = setState {
        copy(selectedIds = if (mediaId in selectedIds) selectedIds - mediaId else selectedIds + mediaId)
    }

    private fun selectedItems(): List<MediaItem> =
        if (currentState.selectedIds.isEmpty()) emptyList() else currentState.items.filter { it.id in currentState.selectedIds }
}
