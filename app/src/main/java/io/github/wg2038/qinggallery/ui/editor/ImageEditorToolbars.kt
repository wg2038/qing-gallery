package io.github.wg2038.qinggallery.ui.editor

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.usecase.CropAspectPreset
import io.github.wg2038.qinggallery.domain.usecase.EditorAdjustments
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterCategory
import io.github.wg2038.qinggallery.domain.usecase.EditorFilterPreset
import io.github.wg2038.qinggallery.domain.usecase.ImageEditorMath
import io.github.wg2038.qinggallery.domain.usecase.MarkupTool
import kotlin.math.roundToInt

@Composable
fun ImageEditorControlsPanel(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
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
            when (state.activeTab) {
                EditorTab.CROP -> CropAndGeometryControls(state, onIntent)
                EditorTab.ADJUST -> AdjustmentsControls(state, onIntent)
                EditorTab.FILTER -> EditorFilterControls(
                    thumbBitmap = state.filterThumbBitmap,
                    selectedPreset = state.filterPreset,
                    filterIntensity = state.filterIntensity,
                    selectedCategory = state.filterCategory,
                    onCategorySelected = { onIntent(ImageEditorIntent.SelectFilterCategory(it)) },
                    onSelectPreset = { onIntent(ImageEditorIntent.SelectFilterPreset(it)) },
                    onIntensityChange = { onIntent(ImageEditorIntent.SetFilterIntensity(it)) },
                )
                EditorTab.MARKUP -> MarkupControls(state, onIntent)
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
                        onClick = { onIntent(ImageEditorIntent.SelectTab(tab)) },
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
                modifier = Modifier.width(38.dp),
            )
            Slider(
                value = state.transform.straightenDegrees,
                onValueChange = { onIntent(ImageEditorIntent.SetStraighten(it)) },
                valueRange = -45f..45f,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { onIntent(ImageEditorIntent.Rotate90Clockwise) }) {
                Icon(QingIcons.RotateRight, contentDescription = stringResource(R.string.editor_rotate))
            }
            IconButton(onClick = { onIntent(ImageEditorIntent.ToggleFlipHorizontal) }) {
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
                    FilterChip(
                        selected = activePreset == preset,
                        onClick = { onIntent(ImageEditorIntent.SelectCropPreset(preset)) },
                        label = { Text(stringResource(labelRes)) },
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
        }
    }
}

@Composable
private fun AdjustmentsControls(
    state: ImageEditorUiState,
    onIntent: (ImageEditorIntent) -> Unit,
) {
    val kind = state.activeAdjustKind
    val (value, range, defaultVal) = adjustSpec(state.adjustments, kind)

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
                modifier = Modifier.width(42.dp),
            )
            Slider(
                value = value,
                onValueChange = { onIntent(ImageEditorIntent.UpdateAdjustmentValue(kind, it)) },
                valueRange = range,
                modifier = Modifier.weight(1f),
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(AdjustSliderKind.entries) { itemKind ->
                FilterChip(
                    selected = itemKind == kind,
                    onClick = { onIntent(ImageEditorIntent.SelectAdjustKind(itemKind)) },
                    label = { Text(stringResource(adjustLabelRes(itemKind))) },
                )
            }
        }
    }
}

/**
 * Shared filter picker for the image and video editors: category chips,
 * full-strength preset thumbnails, and an intensity slider that only appears
 * for a non-original preset so the idle panel stays clean.
 */
@Composable
fun EditorFilterControls(
    thumbBitmap: Bitmap?,
    selectedPreset: EditorFilterPreset,
    filterIntensity: Float,
    selectedCategory: EditorFilterCategory?,
    onCategorySelected: (EditorFilterCategory?) -> Unit,
    onSelectPreset: (EditorFilterPreset) -> Unit,
    onIntensityChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { onCategorySelected(null) },
                label = { Text(stringResource(R.string.editor_filter_category_all)) },
            )
            EditorFilterCategory.entries.forEach { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { onCategorySelected(category) },
                    label = { Text(stringResource(filterCategoryLabelRes(category))) },
                )
            }
        }
        FilterPresetsRow(
            thumbBitmap = thumbBitmap,
            selectedPreset = selectedPreset,
            selectedCategory = selectedCategory,
            onSelect = onSelectPreset,
        )
        AnimatedVisibility(visible = selectedPreset != EditorFilterPreset.ORIGINAL) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        R.string.editor_filter_intensity_value,
                        (filterIntensity.coerceIn(0f, 1f) * 100f).roundToInt(),
                    ),
                    style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(42.dp),
                )
                Slider(
                    value = filterIntensity.coerceIn(0f, 1f),
                    onValueChange = onIntensityChange,
                    valueRange = 0f..1f,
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
    selectedCategory: EditorFilterCategory?,
    onSelect: (EditorFilterPreset) -> Unit,
) {
    val thumbImageBitmap = remember(thumbBitmap) { thumbBitmap?.asImageBitmap() }
    val presets = remember(selectedCategory) {
        ImageEditorMath.presetsForCategory(selectedCategory)
    }
    LazyRow(
        contentPadding = PaddingValues(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(presets) { preset ->
            val matrix = remember(preset) {
                ImageEditorMath.buildPresetColorMatrix4x5(preset)
            }
            val selected = preset == selectedPreset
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
                        .clip(QingShapeTokens.ThumbnailChip)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = QingShapeTokens.ThumbnailChip,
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
    val paletteColors = remember {
        listOf(
            "#FF5252".toColorInt(),
            "#FFB300".toColorInt(),
            "#4CAF50".toColorInt(),
            "#29B6F6".toColorInt(),
            "#FFFFFF".toColorInt(),
            "#1A1C1E".toColorInt(),
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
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
                FilterChip(
                    selected = state.markupTool == tool,
                    onClick = { onIntent(ImageEditorIntent.SelectMarkupTool(tool)) },
                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.markupTool != MarkupTool.MOSAIC_BLUR) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    paletteColors.forEach { argb ->
                        val selected = state.markupColorArgb == argb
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
                                .clickable { onIntent(ImageEditorIntent.SelectMarkupColor(argb)) },
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.editor_mosaic_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.markupTool != MarkupTool.MOSAIC_BLUR) {
                Spacer(Modifier.weight(1f))
            }
            Slider(
                value = state.markupWidthFraction,
                onValueChange = { onIntent(ImageEditorIntent.SetMarkupWidth(it)) },
                valueRange = 0.006f..0.040f,
                modifier = Modifier.width(120.dp),
            )
        }
    }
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
    EditorFilterCategory.MASTER_OPTIC -> R.string.editor_filter_category_master
    EditorFilterCategory.FILM -> R.string.editor_filter_category_film
    EditorFilterCategory.CLASSIC -> R.string.editor_filter_category_classic
}

private fun filterLabelRes(preset: EditorFilterPreset): Int = when (preset) {
    EditorFilterPreset.ORIGINAL -> R.string.editor_filter_original
    EditorFilterPreset.L_CLASSIC -> R.string.editor_filter_l_classic
    EditorFilterPreset.L_VIVID -> R.string.editor_filter_l_vivid
    EditorFilterPreset.L_MONO -> R.string.editor_filter_l_mono
    EditorFilterPreset.H_NATURAL -> R.string.editor_filter_h_natural
    EditorFilterPreset.H_DUSK_BLUE -> R.string.editor_filter_h_dusk_blue
    EditorFilterPreset.Z_NATURAL -> R.string.editor_filter_z_natural
    EditorFilterPreset.Z_WARM -> R.string.editor_filter_z_warm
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
