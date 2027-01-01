@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.core.designsystem.component

import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.graphics.shapes.RoundedPolygon

/**
 * Shared Qing Gallery loading indicator, delegating directly to the official Material 3
 * Expressive [LoadingIndicator] so rotation cadence, spring morphing, dwell timing and shape
 * sequence follow the platform standard exactly.
 *
 * Call sites keep supplying their own explicit size/color while all indeterminate loading
 * surfaces share this single wrapper.
 */
@Composable
fun QingMorphingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    polygons: List<RoundedPolygon> = LoadingIndicatorDefaults.IndeterminateIndicatorPolygons,
) {
    LoadingIndicator(
        modifier = modifier,
        color = color,
        polygons = polygons,
    )
}
