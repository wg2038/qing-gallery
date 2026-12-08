@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.materialkolor.dynamicColorScheme
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingAmoledPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import java.util.concurrent.ConcurrentHashMap

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTopBar(
    onNavigateBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    LargeTopAppBar(
        title = {
            Text(
                text = stringResource(R.string.settings_title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = QingIcons.Back,
                    contentDescription = stringResource(R.string.viewer_back),
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        scrollBehavior = scrollBehavior,
    )
}

@Composable
fun SettingsSectionHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.emphasized(),
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 6.dp, top = 8.dp),
    )
}

@Composable
fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    horizontalPadding: Dp = 0.dp,
    verticalPadding: Dp = 8.dp,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = resolveSettingsListItemMinHeight(subtitle))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(SettingsItemIconSize),
        )
        Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
        SettingsRowTextBlock(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            thumbContent = {
                Icon(
                    imageVector = if (checked) QingIcons.Check else QingIcons.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                )
            },
        )
    }
}

@Composable
fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val hasSubtitle = !subtitle.isNullOrBlank()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = resolveSettingsListItemMinHeight(subtitle))
            .clickable(onClick = onClick)
            .padding(
                horizontal = SettingsItemHorizontalPadding,
                vertical = if (hasSubtitle) 14.dp else 16.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(SettingsItemIconSize),
        )
        Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
        SettingsRowTextBlock(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
private fun SettingsRowTextBlock(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
) {
    if (!subtitle.isNullOrBlank()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier,
        )
    }
}

@Immutable
internal data class PaletteSwatchColors(
    val primary: Color,
    val primaryContainer: Color,
    val surfaceContainerHighest: Color,
    val onPrimary: Color,
)

internal object PaletteSwatchColorCache {
    private val cache = ConcurrentHashMap<Triple<QingSeedPalette, Boolean, Boolean>, PaletteSwatchColors>()

    fun get(
        palette: QingSeedPalette,
        isDark: Boolean,
        amoled: Boolean,
    ): PaletteSwatchColors {
        val effectiveAmoled = amoled && isDark
        val key = Triple(palette, isDark, effectiveAmoled)
        return cache.computeIfAbsent(key) {
            val baseScheme = dynamicColorScheme(
                seedColor = palette.seedColor,
                isDark = isDark,
                isAmoled = effectiveAmoled,
                style = palette.paletteStyle,
            )
            val scheme = if (effectiveAmoled) {
                QingAmoledPalette.apply(baseScheme)
            } else {
                baseScheme
            }
            PaletteSwatchColors(
                primary = scheme.primary,
                primaryContainer = scheme.primaryContainer,
                surfaceContainerHighest = scheme.surfaceContainerHighest,
                onPrimary = scheme.onPrimary,
            )
        }
    }

    internal fun size(): Int = cache.size

    internal fun clearForTest() {
        cache.clear()
    }
}

private val PaletteSwatchMorph = Morph(
    start = MaterialShapes.Circle,
    end = MaterialShapes.Cookie9Sided,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun resolvePaletteSwatchShape(morphProgress: Float): Shape = when {
    morphProgress <= 0.001f -> CircleShape
    morphProgress >= 0.999f -> MorphPolygonShape(PaletteSwatchMorph, 1f)
    else -> MorphPolygonShape(PaletteSwatchMorph, morphProgress)
}

@Composable
fun SettingsPaletteSwatch(
    palette: QingSeedPalette,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val isDark = LocalQingIsDarkTheme.current
    val amoled = LocalQingThemeConfig.current.amoledPureBlack && isDark
    val swatchColors = remember(palette, isDark, amoled) {
        PaletteSwatchColorCache.get(
            palette = palette,
            isDark = isDark,
            amoled = amoled,
        )
    }
    val morphProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "palette_morph",
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.05f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "palette_scale",
    )
    // M3E feedback is a spring squish, not a rectangle ripple: the swatch silhouette is the
    // target, so an unclipped ripple read as a square shadow on a round control.
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "palette_press",
    )
    val shape = remember(morphProgress) { resolvePaletteSwatchShape(morphProgress) }
    val ringColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    val ringWidth = if (selected) 2.5.dp else 1.dp
    val label = stringResource(palette.labelRes)

    Box(
        modifier = Modifier
            .size(44.dp)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .graphicsLayer {
                    val combined = scale * pressScale
                    scaleX = combined
                    scaleY = combined
                }
                .clip(shape)
                .border(ringWidth, ringColor, shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawArc(
                    color = swatchColors.primary,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = true,
                )
                drawArc(
                    color = swatchColors.primaryContainer,
                    startAngle = 90f,
                    sweepAngle = 90f,
                    useCenter = true,
                )
                drawArc(
                    color = swatchColors.surfaceContainerHighest,
                    startAngle = 0f,
                    sweepAngle = 90f,
                    useCenter = true,
                )
            }
            if (selected) {
                Surface(
                    modifier = Modifier.size(18.dp),
                    shape = CircleShape,
                    color = swatchColors.primary,
                    contentColor = swatchColors.onPrimary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AboutQingCard(
    shape: RoundedCornerShape = QingShapeTokens.AlbumCard,
    onClick: () -> Unit = {},
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .qingSpringPress(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = M3eListOneLineMinHeight)
                .padding(horizontal = SettingsItemHorizontalPadding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = MaterialShapes.Cookie9Sided.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = QingIcons.brandMarkPainter(),
                        contentDescription = null,
                        modifier = Modifier.size(SettingsItemIconSize),
                    )
                }
            }
            Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
            Text(
                text = stringResource(R.string.brand_name_en),
                style = MaterialTheme.typography.titleSmall.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
