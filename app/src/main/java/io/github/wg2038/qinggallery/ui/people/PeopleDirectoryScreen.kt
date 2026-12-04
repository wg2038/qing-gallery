package io.github.wg2038.qinggallery.ui.people

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.data.worker.AiIndexingWorker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleDirectoryScreen(
    viewModel: PeopleDirectoryViewModel,
    onNavigateBack: () -> Unit,
    onOpenPersonDetail: (Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    val localModelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onIntent(PeopleDirectoryIntent.ImportModelUri(uri))
        }
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PeopleDirectoryEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                }
                PeopleDirectoryEffect.EnqueueAiIndexing -> {
                    AiIndexingWorker.enqueueIncremental(context.applicationContext)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (state.isMergeMode) {
                            stringResource(R.string.people_merge_count_title, state.mergeSelectedIds.size)
                        } else {
                            stringResource(R.string.people_title)
                        },
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (state.isMergeMode) {
                                viewModel.onIntent(PeopleDirectoryIntent.ToggleMergeMode)
                            } else {
                                onNavigateBack()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (state.isMergeMode) QingIcons.Close else QingIcons.Back,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                },
                actions = {
                    if (state.isMergeMode) {
                        Button(
                            enabled = state.mergeSelectedIds.size >= 2,
                            onClick = { viewModel.onIntent(PeopleDirectoryIntent.MergeSelectedClicked) },
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Icon(QingIcons.Merge, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.people_merge_action))
                        }
                    } else {
                        if (state.people.size >= 2) {
                            TextButton(onClick = { viewModel.onIntent(PeopleDirectoryIntent.ToggleMergeMode) }) {
                                Text(stringResource(R.string.people_merge_action))
                            }
                        }
                        IconButton(
                            enabled = !state.isScanningNow,
                            onClick = { viewModel.onIntent(PeopleDirectoryIntent.TriggerAiScanClicked) },
                        ) {
                            if (state.isScanningNow) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(QingIcons.Refresh, contentDescription = stringResource(R.string.settings_rescan_media))
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            item(key = "model_setup_banner", span = { GridItemSpan(3) }) {
                FaceModelStatusCard(
                    modelState = state.modelState,
                    indexedOcrCount = state.indexedOcrCount,
                    detectedFaceMediaCount = state.detectedFaceMediaCount,
                    onDownloadClick = { viewModel.onIntent(PeopleDirectoryIntent.DownloadModelClicked) },
                    onCancelDownloadClick = { viewModel.onIntent(PeopleDirectoryIntent.CancelModelDownloadClicked) },
                    onImportLocalClick = { localModelPicker.launch(arrayOf("*/*")) },
                    onDeleteModelClick = { viewModel.onIntent(PeopleDirectoryIntent.DeleteModelClicked) },
                )
            }

            if (state.people.isEmpty()) {
                item(key = "people_empty", span = { GridItemSpan(3) }) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(vertical = 48.dp, horizontal = 16.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = QingIcons.People,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = stringResource(R.string.people_empty_title),
                                style = MaterialTheme.typography.titleMedium.emphasized(),
                            )
                            Text(
                                text = stringResource(R.string.people_empty_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(items = state.people, key = { it.clusterId }) { person ->
                    PersonClusterCard(
                        person = person,
                        isMergeMode = state.isMergeMode,
                        isMergeSelected = person.clusterId in state.mergeSelectedIds,
                        onClick = {
                            if (state.isMergeMode) {
                                viewModel.onIntent(PeopleDirectoryIntent.ToggleMergeCandidate(person.clusterId))
                            } else {
                                onOpenPersonDetail(person.clusterId)
                            }
                        },
                        onLongClick = {
                            if (!state.isMergeMode) {
                                viewModel.onIntent(PeopleDirectoryIntent.ToggleMergeMode)
                            }
                            viewModel.onIntent(PeopleDirectoryIntent.ToggleMergeCandidate(person.clusterId))
                        },
                        onRenameClick = {
                            viewModel.onIntent(PeopleDirectoryIntent.OpenRenameDialog(person))
                        },
                    )
                }
            }
        }
    }

    val renaming = state.renamingCluster
    if (renaming != null) {
        PersonRenameDialog(
            cluster = renaming,
            onDismiss = { viewModel.onIntent(PeopleDirectoryIntent.DismissRenameDialog) },
            onConfirm = { newName ->
                viewModel.onIntent(PeopleDirectoryIntent.ConfirmRename(renaming.clusterId, newName))
            },
        )
    }
}
