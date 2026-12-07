package io.github.wg2038.qinggallery.ui.vault

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.mvi.resolveUiMessage
import io.github.wg2038.qinggallery.data.security.KeystoreVaultKeyProvider
import io.github.wg2038.qinggallery.data.security.PinCredentialHelper
import io.github.wg2038.qinggallery.domain.model.VaultMediaItem
import io.github.wg2038.qinggallery.domain.repository.LockedVaultRepository
import io.github.wg2038.qinggallery.ui.collections.DetailActionPill
import io.github.wg2038.qinggallery.ui.photos.components.SelectionTopBar
import io.github.wg2038.qinggallery.ui.security.BiometricAuthHelper
import io.github.wg2038.qinggallery.ui.security.PinKeypadPanel
import io.github.wg2038.qinggallery.ui.security.PinSetupDialog
import io.github.wg2038.qinggallery.ui.security.SecureWindowEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Delay after the last digit so the filled dots finish their spring before verification starts. */
private const val PIN_AUTO_SUBMIT_DELAY_MS = 100L

@Composable
fun LockedVaultScreen(
    viewModel: LockedVaultViewModel,
    vaultRepository: LockedVaultRepository,
    keyProvider: KeystoreVaultKeyProvider,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = context as? FragmentActivity
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val canBiometric = remember(state.biometricEnabled, state.hasPin, context) {
        state.hasPin && state.biometricEnabled && BiometricAuthHelper.canUseBiometric(context)
    }

    // Vault contents stay out of screenshots, screen recordings and Recents thumbnails for the
    // whole time the Locked Folder is on screen, including the PIN gate and media preview.
    SecureWindowEffect()

    val promptBiometric = {
        if (canBiometric && activity != null) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = resources.getString(R.string.vault_biometric_title),
                subtitle = resources.getString(R.string.vault_biometric_subtitle),
                negativeButtonText = resources.getString(R.string.security_use_pin),
                onSuccess = { viewModel.onIntent(LockedVaultIntent.BiometricAuthenticated) },
            )
        }
    }

    LaunchedEffect(state.isUnlocked, canBiometric) {
        if (!state.isUnlocked && canBiometric) {
            promptBiometric()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is LockedVaultEffect.ShowMessage -> {
                    val msg = resources.resolveUiMessage(
                        resId = effect.messageRes,
                        arg = effect.arg,
                        isPlural = effect.isPlural,
                    )
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        }
    }

    BackHandler(enabled = state.isSelectionMode) {
        viewModel.onIntent(LockedVaultIntent.ClearSelectionClicked)
    }

    // Four digits fully entered: submit automatically after the dots settle (~100ms).
    LaunchedEffect(state.pinInput, state.isUnlocked, state.isVerifyingPin) {
        if (state.isUnlocked || state.isVerifyingPin) return@LaunchedEffect
        if (state.pinInput.length >= PinCredentialHelper.REQUIRED_SETUP_PIN_LENGTH) {
            delay(PIN_AUTO_SUBMIT_DELAY_MS)
            viewModel.onIntent(LockedVaultIntent.SubmitPinClicked)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (state.isUnlocked && state.isSelectionMode) {
                SelectionTopBar(
                    selectedCount = state.selectedIds.size,
                    onClearSelection = { viewModel.onIntent(LockedVaultIntent.ClearSelectionClicked) },
                    onSelectAll = { viewModel.onIntent(LockedVaultIntent.SelectAllClicked) },
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = QingIcons.Back,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.vault_title),
                        style = MaterialTheme.typography.headlineSmall.emphasized(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        bottomBar = {
            if (state.isUnlocked && state.isSelectionMode) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = QingShapeTokens.FloatingNavBar,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 2.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            DetailActionPill(
                                icon = QingIcons.Restore,
                                label = stringResource(R.string.vault_restore_action),
                                tint = MaterialTheme.colorScheme.primary,
                                onClick = { viewModel.onIntent(LockedVaultIntent.RestoreSelectedClicked) },
                            )
                            DetailActionPill(
                                icon = QingIcons.DeleteForever,
                                label = stringResource(R.string.trash_delete_forever_action),
                                tint = MaterialTheme.colorScheme.error,
                                onClick = { viewModel.onIntent(LockedVaultIntent.RequestDeleteSelected) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                ),
        ) {
            when {
                !state.isUnlocked && !state.hasPin -> {
                    VaultNeedsPinSetupState(
                        onCreatePinClick = { viewModel.onIntent(LockedVaultIntent.OpenPinSetup) },
                    )
                }

                !state.isUnlocked -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        PinKeypadPanel(
                            title = stringResource(R.string.vault_unlock_title),
                            subtitle = stringResource(R.string.vault_unlock_subtitle),
                            pin = state.pinInput,
                            errorMessage = state.pinError,
                            showBiometricButton = canBiometric,
                            // Auto-verify once the 4th digit lands, exactly like PinSetupDialog.
                            showActionButton = false,
                            shakeTrigger = state.pinErrorShakeTrigger,
                            onPinChange = { viewModel.onIntent(LockedVaultIntent.PinInputChanged(it)) },
                            onSubmitPin = { viewModel.onIntent(LockedVaultIntent.SubmitPinClicked) },
                            onBiometricClick = promptBiometric,
                        )
                    }
                }

                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        QingExpressiveLoadingIndicator(modifier = Modifier.size(44.dp))
                    }
                }

                state.items.isEmpty() -> {
                    VaultEmptyState()
                }

                else -> {
                    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val gridBottomPadding = navBottomPadding + if (state.isSelectionMode) 88.dp else 12.dp
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(bottom = gridBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.items, key = { it.id }) { item ->
                            VaultGridTile(
                                item = item,
                                isSelectionMode = state.isSelectionMode,
                                isSelected = item.id in state.selectedIds,
                                onClick = { viewModel.onIntent(LockedVaultIntent.ItemTapped(item)) },
                                onLongClick = { viewModel.onIntent(LockedVaultIntent.ToggleSelection(item.id)) },
                            )
                        }
                    }
                }
            }
        }
    }

        val previewVisible = state.previewItem != null
        val previewVisibilityState = remember { MutableTransitionState(false) }
        previewVisibilityState.targetState = previewVisible
        var lastPreviewItem by remember { mutableStateOf<VaultMediaItem?>(null) }

        LaunchedEffect(
            state.previewItem,
            previewVisibilityState.currentState,
            previewVisibilityState.targetState,
        ) {
            val active = state.previewItem
            if (active != null) {
                lastPreviewItem = active
            } else if (!previewVisibilityState.currentState && !previewVisibilityState.targetState) {
                lastPreviewItem = null
            }
        }

        AnimatedVisibility(
            visibleState = previewVisibilityState,
            enter = fadeIn(QingMotionTokens.effectsFast()),
            exit = fadeOut(QingMotionTokens.effectsFast()),
            modifier = Modifier.fillMaxSize(),
        ) {
            val previewItem = state.previewItem ?: lastPreviewItem
            if (previewItem != null) {
                VaultMediaPreviewDialog(
                    item = previewItem,
                    vaultRepository = vaultRepository,
                    keyProvider = keyProvider,
                    isPreviewActive = previewVisible,
                    onRestoreClick = { viewModel.onIntent(LockedVaultIntent.RestoreSingle(previewItem)) },
                    onDeleteClick = { viewModel.onIntent(LockedVaultIntent.DeleteSingle(previewItem)) },
                    onDismiss = { viewModel.onIntent(LockedVaultIntent.ClosePreview) },
                )
            }
        }
    }

    if (state.showPinSetupDialog) {
        PinSetupDialog(
            isChangingExisting = state.hasPin,
            onPinConfirmed = { pin -> viewModel.onIntent(LockedVaultIntent.SetupNewPin(pin)) },
            onDismiss = { viewModel.onIntent(LockedVaultIntent.ClosePinSetup) },
        )
    }

    if (state.showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.onIntent(LockedVaultIntent.DismissDeleteConfirm) },
            title = {
                Text(
                    text = stringResource(R.string.vault_delete_confirm_title),
                    style = MaterialTheme.typography.headlineSmall.emphasized(),
                )
            },
            text = {
                Text(pluralStringResource(
                    R.plurals.vault_delete_confirm_desc,
                    state.selectedIds.size,
                    state.selectedIds.size,
                ))
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.onIntent(LockedVaultIntent.ConfirmDeleteSelected) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = QingShapeTokens.Pill,
                ) {
                    Text(stringResource(R.string.trash_delete_forever_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.onIntent(LockedVaultIntent.DismissDeleteConfirm) }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
