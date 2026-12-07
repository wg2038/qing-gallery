package io.github.wg2038.qinggallery.ui.vault

import android.content.Context
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.data.security.SecurityPreferencesStore
import io.github.wg2038.qinggallery.data.vault.VaultIndexCorruptException
import io.github.wg2038.qinggallery.domain.model.PinVerificationResult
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
) : MviViewModel<LockedVaultUiState, LockedVaultIntent, LockedVaultEffect>(
    initialState = LockedVaultUiState(),
) {

    init {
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
                // Guard against double submits from the auto-verify delay while a check is in flight.
                if (pin.isBlank() || currentState.isVerifyingPin) return
                setState { copy(isVerifyingPin = true) }
                viewModelScope.launch {
                    try {
                        when (val result = securityStore.verifyPin(pin)) {
                            is PinVerificationResult.Success -> unlockVault()

                            is PinVerificationResult.LockedOut -> setState {
                                copy(
                                    isVerifyingPin = false,
                                    pinInput = "",
                                    pinErrorShakeTrigger = pinErrorShakeTrigger + 1,
                                    pinError = appContext.getString(
                                        R.string.security_pin_locked_out,
                                        ((result.retryAfterMillis + 999L) / 1000L).toInt(),
                                    ),
                                )
                            }

                            is PinVerificationResult.WrongPin -> setState {
                                val remaining = result.remainingAttemptsBeforeDelay
                                copy(
                                    isVerifyingPin = false,
                                    pinInput = "",
                                    pinErrorShakeTrigger = pinErrorShakeTrigger + 1,
                                    pinError = if (remaining in 1..2) {
                                        appContext.resources.getQuantityString(
                                            R.plurals.security_pin_attempts_left,
                                            remaining,
                                            remaining,
                                        )
                                    } else {
                                        appContext.getString(R.string.security_pin_wrong)
                                    },
                                )
                            }
                        }
                    } finally {
                        if (currentState.isVerifyingPin) {
                            setState { copy(isVerifyingPin = false) }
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
                        isVerifyingPin = false,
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
                isVerifyingPin = false,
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
            val restoredCount = runCatching { vaultRepository.restoreToPublicGallery(items) }
                .getOrElse { failure ->
                    reportVaultFailure(failure)
                    0
                }
            if (restoredCount > 0) {
                mediaRepository.syncWithMediaStore(forceFullScan = false)
                sendEffect(LockedVaultEffect.ShowMessage(R.plurals.vault_restored_msg, restoredCount, isPlural = true))
            }
            setState { copy(isLoading = false) }
        }
    }

    private fun deleteItems(ids: List<String>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            setState { copy(isLoading = true) }
            val deleted = runCatching { vaultRepository.deletePermanently(ids) }.isSuccess
            if (deleted) {
                sendEffect(LockedVaultEffect.ShowMessage(R.plurals.vault_deleted_msg, ids.size, isPlural = true))
            } else {
                reportVaultFailure(null)
            }
            setState { copy(isLoading = false) }
        }
    }

    /**
     * Surfaces a non-destructive warning: a damaged vault index blocks the operation instead of
     * being rewritten with fewer entries than it really holds.
     */
    private fun reportVaultFailure(failure: Throwable?) {
        val messageRes = if (failure is VaultIndexCorruptException) {
            R.string.vault_index_corrupt_msg
        } else {
            R.string.vault_operation_failed_msg
        }
        sendEffect(LockedVaultEffect.ShowMessage(messageRes))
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
        clearVolatilePreviewCache()
        super.onCleared()
    }
}
