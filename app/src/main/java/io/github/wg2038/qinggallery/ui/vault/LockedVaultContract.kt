package io.github.wg2038.qinggallery.ui.vault

import androidx.annotation.AnyRes
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem

data class LockedVaultUiState(
    val hasPin: Boolean = false,
    val biometricEnabled: Boolean = true,
    val isUnlocked: Boolean = false,
    val isLoading: Boolean = false,
    val items: List<VaultMediaItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val previewItem: VaultMediaItem? = null,
    val showPinSetupDialog: Boolean = false,
    val showDeleteConfirmDialog: Boolean = false,
    val pinInput: String = "",
    val pinError: String? = null,
    /** True while a PIN verification round-trip is in flight (guards duplicate auto-submits). */
    val isVerifyingPin: Boolean = false,
    /** Monotonic counter incremented on every failed PIN attempt to drive the dots shake. */
    val pinErrorShakeTrigger: Int = 0,
) : UiState {
    val isSelectionMode: Boolean get() = selectedIds.isNotEmpty()
}

sealed interface LockedVaultIntent : UiIntent {
    data class PinInputChanged(val pin: String) : LockedVaultIntent
    data object SubmitPinClicked : LockedVaultIntent
    data object BiometricAuthenticated : LockedVaultIntent
    data class SetupNewPin(val pin: String) : LockedVaultIntent
    data object OpenPinSetup : LockedVaultIntent
    data object ClosePinSetup : LockedVaultIntent
    data class ItemTapped(val item: VaultMediaItem) : LockedVaultIntent
    data class ToggleSelection(val id: String) : LockedVaultIntent
    data object SelectAllClicked : LockedVaultIntent
    data object ClearSelectionClicked : LockedVaultIntent
    data object RestoreSelectedClicked : LockedVaultIntent
    data object RequestDeleteSelected : LockedVaultIntent
    data object DismissDeleteConfirm : LockedVaultIntent
    data object ConfirmDeleteSelected : LockedVaultIntent
    data object ClosePreview : LockedVaultIntent
    data class RestoreSingle(val item: VaultMediaItem) : LockedVaultIntent
    data class DeleteSingle(val item: VaultMediaItem) : LockedVaultIntent
    data object LockVaultNow : LockedVaultIntent
}

sealed interface LockedVaultEffect : UiEffect {
    data class ShowMessage(
        @param:AnyRes val messageRes: Int,
        val arg: Int? = null,
        /** Set when [messageRes] points at a `<plurals>` resource and [arg] is its quantity. */
        val isPlural: Boolean = false,
    ) : LockedVaultEffect
}
