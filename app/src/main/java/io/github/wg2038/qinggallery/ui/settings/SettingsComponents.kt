@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.settings

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveBadge
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingIsDarkTheme
import io.github.wg2038.qinggallery.core.designsystem.theme.LocalQingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.MorphPolygonShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.buildColorScheme
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.rememberQingBrandEmblemShape
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTopBar(
    onNavigateBack: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LargeTopAppBar(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxWidth(),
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
                scrolledContainerColor = MaterialTheme.colorScheme.surface,
            ),
            scrollBehavior = scrollBehavior,
        )
    }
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
    enabled: Boolean = true,
) {
    val disabledAlpha = 0.38f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = resolveSettingsListItemMinHeight(subtitle))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = disabledAlpha)
            },
            modifier = Modifier.size(SettingsItemIconSize),
        )
        Spacer(modifier = Modifier.width(SettingsItemIconTitleGap))
        SettingsRowTextBlock(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
            enabled = enabled,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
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
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
    enabled: Boolean = true,
) {
    val titleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val subtitleColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    if (!subtitle.isNullOrBlank()) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.emphasized(),
                color = titleColor,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                color = subtitleColor,
            )
        }
    } else {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.emphasized(),
            color = titleColor,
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

    /**
     * Bumped whenever a background warm-up stores a real scheme. Swatches read it so they swap their
     * placeholder for the resolved palette without the first frame ever running MaterialKolor on the
     * main thread.
     */
    var generation by mutableIntStateOf(0)
        private set

    private fun key(
        palette: QingSeedPalette,
        isDark: Boolean,
        amoled: Boolean,
    ): Triple<QingSeedPalette, Boolean, Boolean> {
        val effectiveAmoled = amoled && isDark
        return Triple(palette, isDark, effectiveAmoled)
    }

    fun get(
        palette: QingSeedPalette,
        isDark: Boolean,
        amoled: Boolean,
    ): PaletteSwatchColors {
        val effectiveAmoled = amoled && isDark
        return cache.computeIfAbsent(key(palette, isDark, amoled)) {
            val scheme = palette.buildColorScheme(
                isDark = isDark,
                amoledPureBlack = effectiveAmoled,
            )
            PaletteSwatchColors(
                primary = scheme.primary,
                primaryContainer = scheme.primaryContainer,
                surfaceContainerHighest = scheme.surfaceContainerHighest,
                onPrimary = scheme.onPrimary,
            )
        }
    }

    /** Cached colors only: never computes, so it is safe on the composition thread. */
    fun peek(
        palette: QingSeedPalette,
        isDark: Boolean,
        amoled: Boolean,
    ): PaletteSwatchColors? = cache[key(palette, isDark, amoled)]

    /**
     * Seed-based approximation drawn until the real tonal palette is ready. Cheap enough for the
     * first frame and close enough that the swap is imperceptible.
     */
    fun placeholder(palette: QingSeedPalette, isDark: Boolean): PaletteSwatchColors {
        val seed = palette.seedColor
        val toneTarget = if (isDark) Color.Black else Color.White
        return PaletteSwatchColors(
            primary = seed,
            primaryContainer = lerp(seed, toneTarget, 0.52f),
            surfaceContainerHighest = lerp(seed, toneTarget, 0.82f),
            onPrimary = if (isDark) Color.Black else Color.White,
        )
    }

    /**
     * Resolves one swatch palette on [Dispatchers.Default] and publishes it. MaterialKolor builds a
     * full tonal palette (several HCT conversions), so this must never run during composition.
     */
    suspend fun warm(
        palette: QingSeedPalette,
        isDark: Boolean,
        amoled: Boolean,
    ) {
        if (peek(palette, isDark, amoled) != null) return
        withContext(Dispatchers.Default) { get(palette, isDark, amoled) }
        generation++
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
    // Reading the cache generation re-runs this remember once a background warm-up lands; until then
    // the cheap seed approximation is drawn instead of blocking composition on MaterialKolor.
    val cacheGeneration = PaletteSwatchColorCache.generation
    val swatchColors = remember(palette, isDark, amoled, cacheGeneration) {
        PaletteSwatchColorCache.peek(
            palette = palette,
            isDark = isDark,
            amoled = amoled,
        ) ?: PaletteSwatchColorCache.placeholder(palette = palette, isDark = isDark)
    }
    LaunchedEffect(palette, isDark, amoled) {
        PaletteSwatchColorCache.warm(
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
                indication = null,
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
    showUpdateBadge: Boolean = false,
    onClick: () -> Unit = {},
) {
    // Built once: the polygon outline is a generated path, not something to rebuild per recompose.
    val brandShape = rememberQingBrandEmblemShape()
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
                shape = brandShape,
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
            QingExpressiveBadge(
                visible = showUpdateBadge,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}
