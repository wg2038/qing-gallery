package io.github.wg2038.qinggallery.ui.vault

import android.content.Context
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.security.AppLockManager
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.launch

/**
 * MVI ViewModel backing the Locked Folder with mandatory per-entry authentication,
 * encrypted storage isolation, restore to public gallery, and permanent secure erase.
 */
class LockedVaultViewModel(
    private val appContext: Context,
    private val vaultRepository: LockedVaultRepository,
    private val mediaRepository: MediaRepository,
    private val securityStore: SecurityPreferencesStore,
    private val appLockManager: AppLockManager,
) : MviViewModel<LockedVaultUiState, LockedVaultIntent, LockedVaultEffect>(
    initialState = LockedVaultUiState(),
) {

    init {
        appLockManager.setVaultScreenActive(true)
        observeSecurityPrefs()
        observeVaultItems()
    }

    private fun observeSecurityPrefs() {
        viewModelScope.launch {
            securityStore.privacySettings.collect { settings ->
                setState {
                    copy(
                        hasPin = settings.hasPin,
                        biometricEnabled = settings.biometricEnabled,
                    )
                }
            }
        }
    }

    private fun observeVaultItems() {
        viewModelScope.launch {
            vaultRepository.observeVaultItems().collect { items ->
                val validIds = items.asSequence().map { it.id }.toHashSet()
                setState {
                    copy(
                        items = items,
                        selectedIds = selectedIds.intersect(validIds),
                        previewItem = previewItem?.takeIf { it.id in validIds },
                    )
                }
            }
        }
    }

    override fun onIntent(intent: LockedVaultIntent) {
        when (intent) {
            is LockedVaultIntent.PinInputChanged -> {
                setState { copy(pinInput = intent.pin, pinError = null) }
            }

            LockedVaultIntent.SubmitPinClicked -> {
                val pin = currentState.pinInput
                viewModelScope.launch {
                    val ok = securityStore.verifyPin(pin)
                    if (ok) {
                        unlockVault()
                    } else {
                        setState {
                            copy(
                                pinInput = "",
                                pinError = appContext.getString(R.string.security_pin_wrong),
                            )
                        }
                    }
                }
            }

            LockedVaultIntent.BiometricAuthenticated -> unlockVault()

            is LockedVaultIntent.SetupNewPin -> {
                viewModelScope.launch {
                    val saved = securityStore.saveNewPin(intent.pin)
                    if (saved) {
                        setState { copy(showPinSetupDialog = false) }
                        unlockVault()
                    }
                }
            }

            LockedVaultIntent.OpenPinSetup -> setState { copy(showPinSetupDialog = true) }
            LockedVaultIntent.ClosePinSetup -> setState { copy(showPinSetupDialog = false) }

            is LockedVaultIntent.ItemTapped -> {
                if (currentState.isSelectionMode) {
                    toggleId(intent.item.id)
                } else {
                    setState { copy(previewItem = intent.item) }
                }
            }

            is LockedVaultIntent.ToggleSelection -> toggleId(intent.id)

            LockedVaultIntent.SelectAllClicked -> {
                val allIds = currentState.items.map { it.id }.toSet()
                setState {
                    val next = if (selectedIds.size == allIds.size && allIds.isNotEmpty()) emptySet() else allIds
                    copy(selectedIds = next)
                }
            }

            LockedVaultIntent.ClearSelectionClicked -> setState { copy(selectedIds = emptySet()) }

            LockedVaultIntent.RestoreSelectedClicked -> {
                val selected = currentState.items.filter { it.id in currentState.selectedIds }
                restoreItems(selected)
            }

            LockedVaultIntent.RequestDeleteSelected -> {
                if (currentState.selectedIds.isNotEmpty()) {
                    setState { copy(showDeleteConfirmDialog = true) }
                }
            }

            LockedVaultIntent.DismissDeleteConfirm -> setState { copy(showDeleteConfirmDialog = false) }

            LockedVaultIntent.ConfirmDeleteSelected -> {
                val ids = currentState.selectedIds.toList()
                setState { copy(showDeleteConfirmDialog = false, selectedIds = emptySet()) }
                deleteItems(ids)
            }

            LockedVaultIntent.ClosePreview -> setState { copy(previewItem = null) }

            is LockedVaultIntent.RestoreSingle -> {
                setState { copy(previewItem = null) }
                restoreItems(listOf(intent.item))
            }

            is LockedVaultIntent.DeleteSingle -> {
                setState { copy(previewItem = null) }
                deleteItems(listOf(intent.item.id))
            }

            LockedVaultIntent.LockVaultNow -> {
                clearVolatilePreviewCache()
                setState {
                    copy(
                        isUnlocked = false,
                        selectedIds = emptySet(),
                        previewItem = null,
                        pinInput = "",
                        pinError = null,
                    )
                }
            }
        }
    }

    private fun unlockVault() {
        setState {
            copy(
                isUnlocked = true,
                isLoading = true,
                pinInput = "",
                pinError = null,
            )
        }
        viewModelScope.launch {
            vaultRepository.refreshFromDisk()
            setState { copy(isLoading = false) }
        }
    }

    private fun restoreItems(items: List<VaultMediaItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            setState { copy(isLoading = true, selectedIds = emptySet()) }
            val restoredCount = vaultRepository.restoreToPublicGallery(items)
            if (restoredCount > 0) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(LockedVaultEffect.ShowMessage(R.string.vault_restored_msg, restoredCount))
            }
            setState { copy(isLoading = false) }
        }
    }

    private fun deleteItems(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            setState { copy(isLoading = true) }
            vaultRepository.deletePermanently(ids)
            sendEffect(LockedVaultEffect.ShowMessage(R.string.vault_deleted_msg, ids.size))
            setState { copy(isLoading = false) }
        }
    }

    private fun toggleId(id: String) {
        setState {
            val next = if (id in selectedIds) selectedIds - id else selectedIds + id
            copy(selectedIds = next)
        }
    }

    private fun clearVolatilePreviewCache() {
        runCatching {
            SingletonImageLoader.get(appContext).memoryCache?.clear()
        }
    }

    override fun onCleared() {
        appLockManager.setVaultScreenActive(false)
        clearVolatilePreviewCache()
        super.onCleared()
    }
}
