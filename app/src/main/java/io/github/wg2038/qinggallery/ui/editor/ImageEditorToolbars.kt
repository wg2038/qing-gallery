@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingEditorHaptics
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveSlider
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveToggleChip
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterCategory
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import kotlin.math.abs
import kotlin.math.roundToInt

private val IMAGE_EDITOR_DECK_HEIGHT = 140.dp

@Composable
fun ImageEditorControlsPanel(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = QingShapeTokens.SheetTop,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            // Fixed deck height keeps Scaffold's innerPadding constant across tab switches so the
            // canvas never resizes or jumps; fade-through handoff avoids ghosting between tool sets.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IMAGE_EDITOR_DECK_HEIGHT),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = state.activeTab,
                    transitionSpec = {
                        fadeIn(QingMotionTokens.panelFadeIn())
                            .togetherWith(fadeOut(QingMotionTokens.panelFadeOut()))
                    },
                    label = "editor_tab_panel",
                ) { tab ->
                    when (tab) {
                        EditorTab.CROP -> CropAndGeometryControls(state, onIntent)
                        EditorTab.ADJUST -> AdjustmentsControls(state, onIntent)
                        EditorTab.FILTER -> EditorFilterControls(
                            thumbBitmap = state.filterThumbBitmap,
                            selectedPreset = state.filterPreset,
                            selectedCategory = state.filterCategory,
                            onCategorySelected = { onIntent(ImageEditorIntent.SelectFilterCategory(it)) },
                            onSelectPreset = { onIntent(ImageEditorIntent.SelectFilterPreset(it)) },
                        )
                        EditorTab.MARKUP -> MarkupControls(state, onIntent)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                EditorTab.entries.forEach { tab ->
                    val (labelRes, icon) = when (tab) {
                        EditorTab.CROP -> R.string.editor_tab_crop to QingIcons.Crop
                        EditorTab.ADJUST -> R.string.editor_tab_adjust to QingIcons.Tune
                        EditorTab.FILTER -> R.string.editor_tab_filters to QingIcons.Filter
                        EditorTab.MARKUP -> R.string.editor_tab_markup to QingIcons.Brush
                    }
                    NavigationBarItem(
                        selected = state.activeTab == tab,
                        onClick = {
                            QingEditorHaptics.confirm(view)
                            onIntent(ImageEditorIntent.SelectTab(tab))
                        },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(stringResource(labelRes), maxLines = 1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CropAndGeometryControls(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
) {
    val view = LocalView.current
    var straightenLocked by remember { mutableStateOf(false) }
    var lastStraightenStep by remember {
        mutableIntStateOf(state.transform.straightenDegrees.roundToInt())
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "${state.transform.straightenDegrees.roundToInt()}°",
                style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(44.dp),
            )
            QingExpressiveSlider(
                value = state.transform.straightenDegrees,
                onValueChange = { raw ->
                    val wasLocked = straightenLocked
                    val (mapped, nowLocked) = ImageEditorMath.straightenWithMagnet(raw, straightenLocked)
                    straightenLocked = nowLocked
                    val step = mapped.roundToInt()
                    if (!wasLocked && nowLocked) {
                        QingEditorHaptics.confirm(view)
                        lastStraightenStep = step
                    } else if (step != lastStraightenStep) {
                        QingEditorHaptics.tick(view)
                        lastStraightenStep = step
                    }
                    onIntent(ImageEditorIntent.SetStraighten(mapped))
                },
                valueRange = -45f..45f,
                steps = 89,
                centerValue = 0f,
                stopIndicatorCount = 19,
                hapticsEnabled = false,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                QingEditorHaptics.confirm(view)
                onIntent(ImageEditorIntent.Rotate90Clockwise)
            }) {
                Icon(QingIcons.RotateRight, contentDescription = stringResource(R.string.editor_rotate))
            }
            IconButton(onClick = {
                QingEditorHaptics.confirm(view)
                onIntent(ImageEditorIntent.ToggleFlipHorizontal)
            }) {
                Icon(QingIcons.Flip, contentDescription = stringResource(R.string.editor_flip))
            }
        }

        val activePreset = state.transform.cropPreset
        val displayPresets = listOf(
            CropAspectPreset.FREE,
            CropAspectPreset.ORIGINAL,
            CropAspectPreset.SQUARE_1_1,
            if (activePreset == CropAspectPreset.RATIO_3_4) CropAspectPreset.RATIO_3_4 else CropAspectPreset.RATIO_4_3,
            if (activePreset == CropAspectPreset.RATIO_2_3) CropAspectPreset.RATIO_2_3 else CropAspectPreset.RATIO_3_2,
            if (activePreset == CropAspectPreset.RATIO_9_16) CropAspectPreset.RATIO_9_16 else CropAspectPreset.RATIO_16_9,
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
            ) {
                displayPresets.forEach { preset ->
                    val labelRes = when (preset) {
                        CropAspectPreset.FREE -> R.string.editor_aspect_free
                        CropAspectPreset.ORIGINAL -> R.string.editor_aspect_original
                        CropAspectPreset.SQUARE_1_1 -> R.string.editor_aspect_1_1
                        CropAspectPreset.RATIO_4_3 -> R.string.editor_aspect_4_3
                        CropAspectPreset.RATIO_3_4 -> R.string.editor_aspect_3_4
                        CropAspectPreset.RATIO_3_2 -> R.string.editor_aspect_3_2
                        CropAspectPreset.RATIO_2_3 -> R.string.editor_aspect_2_3
                        CropAspectPreset.RATIO_16_9 -> R.string.editor_aspect_16_9
                        CropAspectPreset.RATIO_9_16 -> R.string.editor_aspect_9_16
                    }
                    val presetRequester = remember(preset) { BringIntoViewRequester() }
                    val isPresetSelected = activePreset == preset
                    LaunchedEffect(isPresetSelected) {
                        if (isPresetSelected) presetRequester.bringIntoView()
                    }
                    QingExpressiveToggleChip(
                        selected = isPresetSelected,
                        onClick = {
                            QingEditorHaptics.tick(view)
                            onIntent(ImageEditorIntent.SelectCropPreset(preset))
                        },
                        label = stringResource(labelRes),
                        modifier = Modifier.bringIntoViewRequester(presetRequester),
                    )
                }
            }

            AnimatedVisibility(visible = state.canSwapCropAspect) {
                val resolvedRatio = activePreset.resolveRatio(
                    imageAspect = state.currentStageAspect,
                    originalSwapped = state.transform.isOriginalAspectSwapped,
                ) ?: 1f
                FilledTonalIconButton(
                    onClick = { onIntent(ImageEditorIntent.SwapCropAspect) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (resolvedRatio >= 1f) QingIcons.CropPortrait else QingIcons.CropLandscape,
                        contentDescription = stringResource(R.string.editor_swap_aspect),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Explicit crop confirmation folded into the aspect row so Crop stays two rows tall.
            val isCropApplied = state.isCropApplied
            val canToggleCrop = isCropApplied || !state.transform.cropRect.isFullFrame
            if (isCropApplied) {
                FilledTonalButton(
                    enabled = canToggleCrop,
                    onClick = {
                        QingEditorHaptics.tick(view)
                        onIntent(ImageEditorIntent.ToggleCropApplied)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(QingIcons.Crop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.editor_adjust_crop),
                        maxLines = 1,
                    )
                }
            } else {
                Button(
                    enabled = canToggleCrop,
                    onClick = {
                        QingEditorHaptics.confirm(view)
                        onIntent(ImageEditorIntent.ToggleCropApplied)
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(QingIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.editor_apply_crop),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AdjustmentsControls(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
) {
    val view = LocalView.current
    val kind = state.activeAdjustKind
    val (value, range, defaultVal) = adjustSpec(state.adjustments, kind)
    val isBipolar = kind != AdjustSliderKind.SHARPNESS
    val sliderStep = if (isBipolar) {
        ImageEditorMath.bipolarStepForValue(value, range.start, range.endInclusive, defaultVal)
    } else {
        ImageEditorMath.unidirectionalStepForValue(value, range.start, range.endInclusive)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val pct = (((value - defaultVal) / ((range.endInclusive - range.start) * 0.5f)) * 100f).roundToInt()
            Text(
                text = if (pct > 0) "+$pct" else "$pct",
                style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(44.dp),
            )
            QingExpressiveSlider(
                value = sliderStep.toFloat(),
                onValueChange = { stepFloat ->
                    val step = stepFloat.roundToInt()
                    val internal = if (isBipolar) {
                        ImageEditorMath.bipolarValueForStep(step, range.start, range.endInclusive, defaultVal)
                    } else {
                        ImageEditorMath.unidirectionalValueForStep(step, range.start, range.endInclusive)
                    }
                    onIntent(ImageEditorIntent.UpdateAdjustmentValue(kind, internal))
                },
                valueRange = if (isBipolar) -5f..5f else 0f..5f,
                steps = if (isBipolar) 9 else 4,
                centerValue = if (isBipolar) 0f else null,
                modifier = Modifier.weight(1f),
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(AdjustSliderKind.entries) { itemKind ->
                val itemRequester = remember(itemKind) { BringIntoViewRequester() }
                val isItemSelected = itemKind == kind
                LaunchedEffect(isItemSelected) {
                    if (isItemSelected) itemRequester.bringIntoView()
                }
                QingExpressiveToggleChip(
                    selected = isItemSelected,
                    onClick = {
                        QingEditorHaptics.tick(view)
                        onIntent(ImageEditorIntent.SelectAdjustKind(itemKind))
                    },
                    label = stringResource(adjustLabelRes(itemKind)),
                    showModifiedDot = isAdjustModified(state.adjustments, itemKind),
                    modifier = Modifier.bringIntoViewRequester(itemRequester),
                )
            }
        }
    }
}

/**
 * Shared filter picker for the image and video editors: category chips and
 * full-strength preset thumbnails in a fixed two-row deck. Filter intensity is
 * shown in the floating [EditorFilterIntensityPill] over the preview stage.
 */
@Composable
fun EditorFilterControls(
    thumbBitmap: Bitmap?,
    selectedPreset: EditorFilterPreset,
    selectedCategory: EditorFilterCategory,
    onCategorySelected: (EditorFilterCategory) -> Unit,
    onSelectPreset: (EditorFilterPreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    // No horizontal padding on the column itself: the preset LazyRow owns its 16dp edge inset via
    // contentPadding so items can scroll flush to the panel edges instead of being clipped 16dp in.
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .horizontalScroll(rememberScrollState()),
        ) {
            EditorFilterCategory.entries.forEach { category ->
                val categoryRequester = remember(category) { BringIntoViewRequester() }
                val isCategorySelected = selectedCategory == category
                LaunchedEffect(isCategorySelected) {
                    if (isCategorySelected) categoryRequester.bringIntoView()
                }
                QingExpressiveToggleChip(
                    selected = isCategorySelected,
                    onClick = {
                        QingEditorHaptics.tick(view)
                        onCategorySelected(category)
                    },
                    label = stringResource(filterCategoryLabelRes(category)),
                    modifier = Modifier.bringIntoViewRequester(categoryRequester),
                )
            }
        }
        FilterPresetsRow(
            thumbBitmap = thumbBitmap,
            selectedPreset = selectedPreset,
            selectedCategory = selectedCategory,
            onSelect = onSelectPreset,
        )
    }
}

/**
 * Floating M3E pill overlaying the bottom of the editor preview stage to tune filter intensity
 * without inflating or leaving empty space inside the filter toolbar.
 */
@Composable
internal fun EditorFilterIntensityPill(
    visible: Boolean,
    filterIntensity: Float,
    onIntensityChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 2 },
        exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 2 },
        modifier = modifier,
    ) {
        Surface(
            shape = QingShapeTokens.Pill,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
            tonalElevation = 2.dp,
            shadowElevation = 2.dp,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                val intensityStep = ImageEditorMath.filterIntensityToStep(filterIntensity)
                Text(
                    text = stringResource(
                        R.string.editor_filter_intensity_value,
                        intensityStep,
                    ),
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(44.dp),
                )
                QingExpressiveSlider(
                    value = intensityStep.toFloat(),
                    onValueChange = { stepFloat ->
                        onIntensityChange(
                            ImageEditorMath.filterIntensityForStep(stepFloat.roundToInt()),
                        )
                    },
                    valueRange = 0f..10f,
                    steps = 9,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun FilterPresetsRow(
    thumbBitmap: Bitmap?,
    selectedPreset: EditorFilterPreset,
    selectedCategory: EditorFilterCategory,
    onSelect: (EditorFilterPreset) -> Unit,
) {
    val thumbImageBitmap = remember(thumbBitmap) { thumbBitmap?.asImageBitmap() }
    val presets = remember(selectedCategory) {
        ImageEditorMath.presetsForCategory(selectedCategory)
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(presets) { preset ->
            val matrix = remember(preset) {
                ImageEditorMath.buildPresetColorMatrix4x5(preset)
            }
            val selected = preset == selectedPreset
            val thumbCorner by animateDpAsState(
                targetValue = if (selected) 16.dp else 12.dp,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "filter_thumb_corner",
            )
            val thumbScale by animateFloatAsState(
                targetValue = if (selected) 1.04f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                label = "filter_thumb_scale",
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(QingShapeTokens.ThumbnailChip)
                    .clickable { onSelect(preset) }
                    .padding(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                        .clip(RoundedCornerShape(thumbCorner))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(thumbCorner),
                        ),
                ) {
                    if (thumbImageBitmap != null) {
                        Image(
                            bitmap = thumbImageBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(ColorMatrix(matrix)),
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
                Text(
                    text = stringResource(filterLabelRes(preset)),
                    style = MaterialTheme.typography.labelSmall.emphasized(),
                    fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MarkupControls(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
) {
    val view = LocalView.current
    val paletteColors = remember {
        listOf(
            "#FF5252".toColorInt(),
            "#FFB300".toColorInt(),
            "#4CAF50".toColorInt(),
            "#29B6F6".toColorInt(),
            "#AB47BC".toColorInt(),
            "#FFFFFF".toColorInt(),
            "#616161".toColorInt(),
            "#1A1C1E".toColorInt(),
        )
    }
    val isMosaic = state.markupTool == MarkupTool.MOSAIC_BLUR
    val paletteVisible = state.markupPaletteExpanded && !isMosaic

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        // Tools and palette share one 48dp slot and crossfade in place, so
        // the palette never half-covers the tool buttons underneath it.
        AnimatedContent(
            targetState = paletteVisible,
            transitionSpec = {
                (fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                    scaleIn(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        initialScale = 0.95f,
                    )).togetherWith(
                    fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                        scaleOut(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            targetScale = 0.95f,
                        ),
                )
            },
            label = "markup_tools_or_palette",
        ) { expanded ->
            if (!expanded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .horizontalScroll(rememberScrollState()),
                ) {
                    MarkupTool.entries.forEach { tool ->
                        val (labelRes, icon) = when (tool) {
                            MarkupTool.BRUSH -> R.string.editor_tool_brush to QingIcons.Brush
                            MarkupTool.HIGHLIGHTER -> R.string.editor_tool_highlighter to QingIcons.Highlighter
                            MarkupTool.RECTANGLE -> R.string.editor_tool_rect to QingIcons.RectShape
                            MarkupTool.ARROW -> R.string.editor_tool_arrow to QingIcons.ArrowShape
                            MarkupTool.MOSAIC_BLUR -> R.string.editor_tool_mosaic to QingIcons.MosaicBlur
                        }
                        val toolRequester = remember(tool) { BringIntoViewRequester() }
                        val isToolSelected = state.markupTool == tool
                        LaunchedEffect(isToolSelected) {
                            if (isToolSelected) toolRequester.bringIntoView()
                        }
                        QingExpressiveToggleChip(
                            selected = isToolSelected,
                            onClick = {
                                QingEditorHaptics.confirm(view)
                                onIntent(ImageEditorIntent.SelectMarkupTool(tool))
                            },
                            label = stringResource(labelRes),
                            leadingIcon = icon,
                            compact = true,
                            modifier = Modifier.bringIntoViewRequester(toolRequester),
                        )
                    }
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            paletteColors.forEach { argb ->
                                val selected = state.markupColorArgb == argb
                                val corner by animateDpAsState(
                                    targetValue = if (selected) 10.dp else 14.dp,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    label = "markup_swatch_corner",
                                )
                                val swatchSize by animateDpAsState(
                                    targetValue = if (selected) 30.dp else 28.dp,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                    label = "markup_swatch_size",
                                )
                                val swatchColor = Color(argb)
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(swatchSize)
                                        .clip(RoundedCornerShape(corner))
                                        .background(swatchColor)
                                        .border(
                                            width = 1.5.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            },
                                            shape = RoundedCornerShape(corner),
                                        )
                                        .clickable {
                                            QingEditorHaptics.confirm(view)
                                            onIntent(ImageEditorIntent.SelectMarkupColor(argb))
                                        },
                                ) {
                                    if (selected) {
                                        val luminance = 0.2126f * swatchColor.red +
                                            0.7152f * swatchColor.green +
                                            0.0722f * swatchColor.blue
                                        Icon(
                                            QingIcons.Check,
                                            contentDescription = null,
                                            tint = if (luminance > 0.6f) Color.Black else Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            AnimatedVisibility(
                visible = !isMosaic,
                enter = fadeIn(tween(220)) +
                    expandHorizontally(
                        expandFrom = Alignment.Start,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ),
                exit = fadeOut(tween(180)) +
                    shrinkHorizontally(
                        shrinkTowards = Alignment.Start,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = {
                            val next = !state.markupPaletteExpanded
                            if (next) QingEditorHaptics.tick(view) else QingEditorHaptics.confirm(view)
                            onIntent(ImageEditorIntent.SetMarkupPaletteExpanded(next))
                        },
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(state.markupColorArgb))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            )
                            Icon(
                                imageVector = if (state.markupPaletteExpanded) {
                                    QingIcons.ExpandLess
                                } else {
                                    QingIcons.ExpandMore
                                },
                                contentDescription = stringResource(R.string.editor_markup_color),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                }
            }
            QingExpressiveSlider(
                value = ImageEditorMath.markupWidthStepForValue(state.markupWidthFraction).toFloat(),
                onValueChange = { stepFloat ->
                    onIntent(
                        ImageEditorIntent.SetMarkupWidth(
                            ImageEditorMath.markupWidthForStep(stepFloat.roundToInt()),
                        ),
                    )
                },
                valueRange = 1f..5f,
                steps = 3,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun isAdjustModified(adj: EditorAdjustments, kind: AdjustSliderKind): Boolean {
    val (value, _, defaultValue) = adjustSpec(adj, kind)
    return abs(value - defaultValue) > 0.001f
}

private fun adjustSpec(
    adj: EditorAdjustments,
    kind: AdjustSliderKind,
): Triple<Float, ClosedFloatingPointRange<Float>, Float> = when (kind) {
    AdjustSliderKind.BRIGHTNESS -> Triple(adj.brightness, -0.45f..0.45f, 0f)
    AdjustSliderKind.CONTRAST -> Triple(adj.contrast, 0.55f..1.75f, 1f)
    AdjustSliderKind.SATURATION -> Triple(adj.saturation, 0f..1.9f, 1f)
    AdjustSliderKind.HIGHLIGHTS -> Triple(adj.highlights, -0.5f..0.5f, 0f)
    AdjustSliderKind.SHADOWS -> Triple(adj.shadows, -0.5f..0.5f, 0f)
    AdjustSliderKind.WARMTH -> Triple(adj.warmth, -0.8f..0.8f, 0f)
    AdjustSliderKind.SHARPNESS -> Triple(adj.sharpness, 0f..1f, 0f)
}

private fun adjustLabelRes(kind: AdjustSliderKind): Int = when (kind) {
    AdjustSliderKind.BRIGHTNESS -> R.string.editor_adj_brightness
    AdjustSliderKind.CONTRAST -> R.string.editor_adj_contrast
    AdjustSliderKind.SATURATION -> R.string.editor_adj_saturation
    AdjustSliderKind.HIGHLIGHTS -> R.string.editor_adj_highlights
    AdjustSliderKind.SHADOWS -> R.string.editor_adj_shadows
    AdjustSliderKind.WARMTH -> R.string.editor_adj_warmth
    AdjustSliderKind.SHARPNESS -> R.string.editor_adj_sharpness
}

private fun filterCategoryLabelRes(category: EditorFilterCategory): Int = when (category) {
    EditorFilterCategory.ALL -> R.string.editor_filter_category_all
    EditorFilterCategory.OPTICAL -> R.string.editor_filter_category_optical
    EditorFilterCategory.FILM -> R.string.editor_filter_category_film
    EditorFilterCategory.CLASSIC -> R.string.editor_filter_category_classic
}

private fun filterLabelRes(preset: EditorFilterPreset): Int = when (preset) {
    EditorFilterPreset.ORIGINAL -> R.string.editor_filter_original
    EditorFilterPreset.L_CLASSIC -> R.string.editor_filter_l_classic
    EditorFilterPreset.L_VIVID -> R.string.editor_filter_l_vivid
    EditorFilterPreset.L_MONOCHROM -> R.string.editor_filter_l_monochrom
    EditorFilterPreset.H_NATURAL -> R.string.editor_filter_h_natural
    EditorFilterPreset.H_XPAN -> R.string.editor_filter_h_xpan
    EditorFilterPreset.Z_NATURAL -> R.string.editor_filter_z_natural
    EditorFilterPreset.Z_TEXTURED -> R.string.editor_filter_z_textured
    EditorFilterPreset.FILM_SLIDE_CLASSIC -> R.string.editor_filter_film_slide
    EditorFilterPreset.FILM_PORTRAIT_NEGATIVE -> R.string.editor_filter_film_portrait
    EditorFilterPreset.FILM_STREET_CHROME -> R.string.editor_filter_film_street
    EditorFilterPreset.VIVID -> R.string.editor_filter_vivid
    EditorFilterPreset.WARM_FILM -> R.string.editor_filter_warm_film
    EditorFilterPreset.COOL_CINEMA -> R.string.editor_filter_cool
    EditorFilterPreset.MORNING_FADE -> R.string.editor_filter_fade
    EditorFilterPreset.NOIR_BW -> R.string.editor_filter_noir
    EditorFilterPreset.FOREST_GREEN -> R.string.editor_filter_forest
    EditorFilterPreset.GOLDEN_HOUR -> R.string.editor_filter_golden
}
