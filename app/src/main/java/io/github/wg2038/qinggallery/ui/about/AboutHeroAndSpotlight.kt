package io.github.wg2038.qinggallery.ui.about

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dual-layer concentric M3E hero card featuring an animated fluid radial gradient halo
 * that adapts contrast cleanly across light, dark, and AMOLED pure-black themes.
 */
@Composable
internal fun AboutFluidHeroCard() {
    val transition = rememberInfiniteTransition(label = "about_hero_glow")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "glow_phase",
    )

    val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
    val tertiaryGlow = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
    val outerColor = MaterialTheme.colorScheme.surfaceContainerLow
    val innerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f)

    Surface(
        shape = QingShapeTokens.HeroMemoryCard,
        color = outerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(
                modifier = Modifier
                    .matchParentSize(),
            ) {
                val r = size.maxDimension * 0.72f
                val cx1 = size.width * (0.28f + 0.14f * cos(phase))
                val cy1 = size.height * (0.28f + 0.12f * sin(phase))
                val cx2 = size.width * (0.72f + 0.14f * sin(phase))
                val cy2 = size.height * (0.70f + 0.12f * cos(phase))
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryGlow, Color.Transparent),
                        center = Offset(cx1, cy1),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx1, cy1),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(tertiaryGlow, Color.Transparent),
                        center = Offset(cx2, cy2),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx2, cy2),
                )
            }

            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = innerColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(74.dp),
                        shape = QingExpressiveShapes.sunnyBadge(),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = QingIcons.brandMarkPainter(),
                                contentDescription = null,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.brand_name_en),
                        style = QingTextStyles.mainScreenTitle(),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )

                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.about_version_pill,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE,
                            ),
                            style = QingTextStyles.outfitAccentLabel(),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun AboutAuthorSpotlightCard(
    onOpenProfile: () -> Unit,
    onOpenX: () -> Unit = {},
) {
    val context = LocalContext.current
    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = QingIcons.Person,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                AsyncImage(
                    model = remember {
                        ImageRequest.Builder(context)
                            .data(QingRepoConfig.AUTHOR_AVATAR_URL)
                            .crossfade(true)
                            .build()
                    },
                    contentDescription = QingRepoConfig.AUTHOR_NAME,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = QingRepoConfig.AUTHOR_NAME,
                    style = MaterialTheme.typography.titleLarge.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FilledTonalIconButton(
                    onClick = onOpenProfile,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        painter = QingIcons.githubPainter(),
                        contentDescription = stringResource(R.string.about_github_profile),
                        modifier = Modifier.size(18.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onOpenX,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        painter = QingIcons.xSocialPainter(),
                        contentDescription = stringResource(R.string.about_x_profile),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
