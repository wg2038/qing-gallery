package io.github.wg2038.qinggallery.ui.stitch

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.StitchOrientation
import io.github.wg2038.qinggallery.ui.components.MultiMediaPickerSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongStitchScreen(
    viewModel: LongStitchViewModel,
    onNavigateBack: () -> Unit,
    onSavedExit: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is LongStitchEffect.ShowMessage -> snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                LongStitchEffect.SavedAndFinished -> onSavedExit()
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.stitch_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.onIntent(LongStitchIntent.OpenMediaPicker) }) {
                        Icon(QingIcons.AddPhoto, contentDescription = stringResource(R.string.collage_pick_photos))
                    }
                    Button(
                        enabled = state.orderedImages.size >= 2 && !state.isSaving,
                        onClick = { viewModel.onIntent(LongStitchIntent.SaveStitchClicked) },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(QingIcons.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.editor_save_copy))
                    }
                },
            )
        },
        bottomBar = {
            if (state.orderedImages.size >= 2) {
                LongStitchControlsSheet(state = state, onIntent = viewModel::onIntent)
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (state.orderedImages.size < 2) {
                Text(
                    text = stringResource(R.string.stitch_empty_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (state.orientation == StitchOrientation.VERTICAL) {
                LazyColumn(
                    contentPadding = PaddingValues(state.spacingDp.dp),
                    verticalArrangement = Arrangement.spacedBy(state.spacingDp.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                        .background(Color(state.backgroundArgb)),
                ) {
                    itemsIndexed(state.orderedImages, key = { idx, it -> "${it.id}_$idx" }) { index, item ->
                        StitchSegmentCard(
                            item = item,
                            index = index,
                            total = state.orderedImages.size,
                            isHorizontal = false,
                            onMoveUp = { viewModel.onIntent(LongStitchIntent.MoveItemUp(index)) },
                            onMoveDown = { viewModel.onIntent(LongStitchIntent.MoveItemDown(index)) },
                            onRemove = { viewModel.onIntent(LongStitchIntent.RemoveItemAt(index)) },
                        )
                    }
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(state.spacingDp.dp),
                    horizontalArrangement = Arrangement.spacedBy(state.spacingDp.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 24.dp)
                        .background(Color(state.backgroundArgb)),
                ) {
                    itemsIndexed(state.orderedImages, key = { idx, it -> "${it.id}_$idx" }) { index, item ->
                        StitchSegmentCard(
                            item = item,
                            index = index,
                            total = state.orderedImages.size,
                            isHorizontal = true,
                            onMoveUp = { viewModel.onIntent(LongStitchIntent.MoveItemUp(index)) },
                            onMoveDown = { viewModel.onIntent(LongStitchIntent.MoveItemDown(index)) },
                            onRemove = { viewModel.onIntent(LongStitchIntent.RemoveItemAt(index)) },
                        )
                    }
                }
            }
        }
    }

    if (state.showMediaPicker) {
        MultiMediaPickerSheet(
            title = stringResource(R.string.stitch_pick_photos),
            items = state.availableImages,
            minCount = 2,
            maxCount = 15,
            initialSelectedIds = state.orderedImages.map { it.id },
            onConfirmIds = { viewModel.onIntent(LongStitchIntent.ConfirmPickedIds(it)) },
            onDismiss = {
                if (state.orderedImages.size < 2) onNavigateBack()
                else viewModel.onIntent(LongStitchIntent.DismissMediaPicker)
            },
        )
    }
}

@Composable
private fun StitchSegmentCard(
    item: MediaItem,
    index: Int,
    total: Int,
    isHorizontal: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val aspect = (item.width.toFloat().coerceAtLeast(1f) / item.height.toFloat().coerceAtLeast(1f))
        .coerceIn(0.35f, 2.8f)

    Box(
        modifier = if (isHorizontal) {
            Modifier
                .fillMaxHeight()
                .aspectRatio(aspect)
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
        },
    ) {
        val req = remember(item.contentUri) {
            ImageRequest.Builder(context)
                .data(item.contentUri)
                .crossfade(true)
                .size(1024)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = item.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.6f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                IconButton(enabled = index > 0, onClick = onMoveUp, modifier = Modifier.size(30.dp)) {
                    Icon(QingIcons.ArrowUp, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                IconButton(enabled = index < total - 1, onClick = onMoveDown, modifier = Modifier.size(30.dp)) {
                    Icon(QingIcons.ArrowDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
                if (total > 2) {
                    IconButton(onClick = onRemove, modifier = Modifier.size(30.dp)) {
                        Icon(QingIcons.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LongStitchControlsSheet(
    state: LongStitchUiState,
    onIntent: (LongStitchIntent) -> Unit,
) {
    val bgPalette = remember {
        listOf(AndroidColor.WHITE, AndroidColor.parseColor("#E8ECEF"), AndroidColor.BLACK)
    }
    Surface(
        shape = QingShapeTokens.SheetTop,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                StitchOrientation.entries.forEachIndexed { idx, orient ->
                    val labelRes = if (orient == StitchOrientation.VERTICAL) {
                        R.string.stitch_vertical
                    } else {
                        R.string.stitch_horizontal
                    }
                    SegmentedButton(
                        shape = SegmentedButtonDefaults.itemShape(idx, StitchOrientation.entries.size),
                        selected = state.orientation == orient,
                        onClick = { onIntent(LongStitchIntent.SelectOrientation(orient)) },
                        icon = {
                            Icon(
                                imageVector = if (orient == StitchOrientation.VERTICAL) {
                                    QingIcons.StitchVertical
                                } else {
                                    QingIcons.StitchHorizontal
                                },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.collage_spacing), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.spacingDp,
                    onValueChange = { onIntent(LongStitchIntent.SetSpacing(it)) },
                    valueRange = 0f..24f,
                    modifier = Modifier.weight(1f),
                )
                bgPalette.forEach { argb ->
                    val selected = state.backgroundArgb == argb
                    Box(
                        modifier = Modifier
                            .size(if (selected) 26.dp else 22.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                            .clickable { onIntent(LongStitchIntent.SelectBackgroundColor(argb)) },
                    )
                }
            }
        }
    }
}
