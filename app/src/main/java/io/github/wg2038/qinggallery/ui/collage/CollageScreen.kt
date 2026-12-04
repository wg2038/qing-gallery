package io.github.wg2038.qinggallery.ui.collage

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.usecase.CollageAspectRatio
import io.github.wg2038.qinggallery.domain.usecase.CollageLayoutEngine
import io.github.wg2038.qinggallery.ui.components.MultiMediaPickerSheet
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollageScreen(
    viewModel: CollageViewModel,
    onNavigateBack: () -> Unit,
    onSavedExit: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is CollageEffect.ShowMessage -> snackbarHostState.showSnackbar(resources.getString(effect.messageRes))
                CollageEffect.SavedAndFinished -> onSavedExit()
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.collage_title),
                        style = MaterialTheme.typography.titleMedium.emphasized(),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(QingIcons.Back, contentDescription = stringResource(R.string.viewer_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.onIntent(CollageIntent.OpenMediaPicker) }) {
                        Icon(QingIcons.AddPhoto, contentDescription = stringResource(R.string.collage_pick_photos))
                    }
                    Button(
                        enabled = state.selectedImages.size >= 2 && !state.isSaving,
                        onClick = { viewModel.onIntent(CollageIntent.SaveCollageClicked) },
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
            if (state.selectedImages.size >= 2) {
                CollageControlsSheet(state = state, onIntent = viewModel::onIntent)
            }
        },
    ) { innerPadding ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
        ) {
            if (state.selectedImages.size < 2) {
                Text(
                    text = stringResource(R.string.collage_empty_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                CollageCanvasPreview(
                    state = state,
                    onSlotTap = { viewModel.onIntent(CollageIntent.TapSlotToSwap(it)) },
                )
            }
        }
    }

    if (state.showMediaPicker) {
        MultiMediaPickerSheet(
            title = stringResource(R.string.collage_pick_photos),
            items = state.availableImages,
            minCount = 2,
            maxCount = 9,
            initialSelectedIds = state.selectedImages.map { it.id },
            onConfirmIds = { viewModel.onIntent(CollageIntent.ConfirmPickedIds(it)) },
            onDismiss = {
                if (state.selectedImages.size < 2) onNavigateBack()
                else viewModel.onIntent(CollageIntent.DismissMediaPicker)
            },
        )
    }
}

@Composable
private fun CollageCanvasPreview(
    state: CollageUiState,
    onSlotTap: (Int) -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    Surface(
        shape = QingShapeTokens.ThumbnailChip,
        shadowElevation = 4.dp,
        color = Color(state.backgroundArgb),
        modifier = Modifier.aspectRatio(state.aspectRatio.ratio),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val canvasW = with(density) { maxWidth.toPx().roundToInt().coerceAtLeast(1) }
            val canvasH = with(density) { maxHeight.toPx().roundToInt().coerceAtLeast(1) }
            val spacingPx = with(density) { state.spacingDp.dp.toPx().roundToInt() }
            val rects = remember(canvasW, canvasH, spacingPx, state.slots) {
                CollageLayoutEngine.computePixelRects(canvasW, canvasH, spacingPx, state.slots)
            }
            val cellShape = RoundedCornerShape(state.cornerRadiusDp.dp)

            rects.forEachIndexed { index, rect ->
                val item = state.selectedImages.getOrNull(index) ?: return@forEachIndexed
                val isSwapTarget = state.swapSourceIndex == index
                val wDp = with(density) { rect.width.toDp() }
                val hDp = with(density) { rect.height.toDp() }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(rect.left, rect.top) }
                        .size(wDp, hDp)
                        .clip(cellShape)
                        .then(
                            if (isSwapTarget) {
                                Modifier.border(3.dp, MaterialTheme.colorScheme.primary, cellShape)
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSlotTap(index) },
                ) {
                    val req = remember(item.contentUri) {
                        ImageRequest.Builder(context)
                            .data(item.contentUri)
                            .crossfade(true)
                            .size(540)
                            .build()
                    }
                    AsyncImage(
                        model = req,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CollageControlsSheet(
    state: CollageUiState,
    onIntent: (CollageIntent) -> Unit,
) {
    val bgPalette = remember {
        listOf(
            AndroidColor.WHITE,
            AndroidColor.parseColor("#F3EDF7"),
            AndroidColor.parseColor("#E3E7D8"),
            AndroidColor.parseColor("#18191D"),
            AndroidColor.BLACK,
        )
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                repeat(state.templateCount) { idx ->
                    FilterChip(
                        selected = state.templateIndex == idx,
                        onClick = { onIntent(CollageIntent.SelectTemplate(idx)) },
                        label = { Text(stringResource(R.string.collage_layout_n, idx + 1)) },
                    )
                }
                CollageAspectRatio.entries.forEach { ratio ->
                    val labelRes = when (ratio) {
                        CollageAspectRatio.RATIO_3_4 -> R.string.editor_aspect_3_4
                        CollageAspectRatio.SQUARE_1_1 -> R.string.editor_aspect_1_1
                        CollageAspectRatio.RATIO_4_5 -> R.string.collage_aspect_4_5
                        CollageAspectRatio.RATIO_9_16 -> R.string.collage_aspect_9_16
                    }
                    FilterChip(
                        selected = state.aspectRatio == ratio,
                        onClick = { onIntent(CollageIntent.SelectAspectRatio(ratio)) },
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
                    onValueChange = { onIntent(CollageIntent.SetSpacing(it)) },
                    valueRange = 0f..24f,
                    modifier = Modifier.weight(1f),
                )
                Text(stringResource(R.string.collage_corners), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = state.cornerRadiusDp,
                    onValueChange = { onIntent(CollageIntent.SetCornerRadius(it)) },
                    valueRange = 0f..30f,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.collage_swap_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            .clickable { onIntent(CollageIntent.SelectBackgroundColor(argb)) },
                    )
                }
            }
        }
    }
}
