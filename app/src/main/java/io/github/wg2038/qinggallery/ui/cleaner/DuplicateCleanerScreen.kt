package io.github.wg2038.qinggallery.ui.cleaner

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicateCleanerScreen(
    viewModel: DuplicateCleanerViewModel,
    onNavigateBack: () -> Unit,
    onOpenMediaViewer: (Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val trashLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onIntent(DuplicateCleanerIntent.OnTrashRequestResult(result.resultCode == Activity.RESULT_OK))
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DuplicateCleanerEffect.LaunchSystemTrashRequest -> {
                    trashLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
                is DuplicateCleanerEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.cleaner_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    IconButton(
                        enabled = !state.isScanning,
                        onClick = { viewModel.onIntent(DuplicateCleanerIntent.RescanClicked) },
                    ) {
                        Icon(QingIcons.Refresh, contentDescription = stringResource(R.string.settings_rescan_media))
                    }
                },
            )
        },
        bottomBar = {
            if (!state.isScanning && state.allGroups.isNotEmpty()) {
                CleanerBottomBar(
                    selectedCount = state.selectedDeleteIds.size,
                    reclaimBytes = state.estimatedReclaimBytes,
                    isTrashing = state.isTrashing,
                    onTrashClick = { viewModel.onIntent(DuplicateCleanerIntent.MoveSelectedToTrashClicked) },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isScanning -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.cleaner_scanning_title),
                            style = MaterialTheme.typography.titleMedium.emphasized(),
                        )
                        if (state.scanTotal > 0) {
                            LinearProgressIndicator(
                                progress = { state.scanProcessed.toFloat() / state.scanTotal.toFloat() },
                                modifier = Modifier.width(220.dp),
                            )
                            Text(
                                text = "${state.scanProcessed} / ${state.scanTotal}",
                                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                state.visibleGroups.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(32.dp),
                    ) {
                        Icon(
                            imageVector = QingIcons.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = stringResource(R.string.cleaner_empty_title),
                            style = MaterialTheme.typography.titleMedium.emphasized(),
                        )
                        Text(
                            text = stringResource(R.string.cleaner_empty_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        item(key = "filter_bar") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                FilterChip(
                                    selected = state.filterMode == CleanerFilterMode.ALL,
                                    onClick = {
                                        viewModel.onIntent(DuplicateCleanerIntent.SelectFilterMode(CleanerFilterMode.ALL))
                                    },
                                    label = { Text(stringResource(R.string.cleaner_filter_all, state.allGroups.size)) },
                                )
                                FilterChip(
                                    selected = state.filterMode == CleanerFilterMode.EXACT_ONLY,
                                    onClick = {
                                        viewModel.onIntent(DuplicateCleanerIntent.SelectFilterMode(CleanerFilterMode.EXACT_ONLY))
                                    },
                                    label = { Text(stringResource(R.string.cleaner_filter_exact)) },
                                )
                                Spacer(Modifier.weight(1f))
                                TextButton(
                                    onClick = {
                                        val action = if (state.selectedDeleteIds.isEmpty()) {
                                            DuplicateCleanerIntent.SelectRecommendedAll
                                        } else {
                                            DuplicateCleanerIntent.ClearAllSelections
                                        }
                                        viewModel.onIntent(action)
                                    },
                                ) {
                                    Text(
                                        stringResource(
                                            if (state.selectedDeleteIds.isEmpty()) R.string.cleaner_select_recommended
                                            else R.string.action_clear,
                                        ),
                                    )
                                }
                            }
                        }

                        items(items = state.visibleGroups, key = { it.id }) { group ->
                            DuplicateGroupCard(
                                group = group,
                                selectedDeleteIds = state.selectedDeleteIds,
                                onToggleSelect = { id ->
                                    viewModel.onIntent(DuplicateCleanerIntent.ToggleItemSelection(id))
                                },
                                onPreviewMedia = onOpenMediaViewer,
                            )
                        }
                    }
                }
            }
        }
    }
}
