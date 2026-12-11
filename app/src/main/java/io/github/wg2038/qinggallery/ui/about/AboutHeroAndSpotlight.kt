@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.rememberQingBrandEmblemShape
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.update.QingRepoConfig
import io.github.wg2038.qinggallery.ui.settings.SettingsSegmentedCard
import java.io.File

/**
 * Unframed M3E top hero floating directly on the screen surface with scalloped brand emblem,
 * expressive title, and version pill.
 */
@Composable
internal fun AboutHeroSection() {
    // The scalloped emblem outline is a generated polygon path: build it once per hero, not per
    // recomposition (this surface recomposes on every scroll/offset frame).
    val emblemShape = rememberQingBrandEmblemShape()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier.size(80.dp),
            shape = emblemShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = QingIcons.brandMarkPainter(),
                    contentDescription = null,
                    modifier = Modifier.size(42.dp),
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

@Composable
internal fun AboutAuthorSpotlightCard(
    shape: RoundedCornerShape,
    avatarFile: File? = null,
    avatarVersion: Long = 0L,
    onRefreshAvatar: (() -> Unit)? = null,
    onOpenProfile: () -> Unit,
    onOpenX: () -> Unit = {},
) {
    val context = LocalContext.current
    SettingsSegmentedCard(shape = shape) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .then(
                            if (onRefreshAvatar != null) {
                                Modifier.clickable(onClick = onRefreshAvatar)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = QingIcons.Person,
                                contentDescription = null,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    if (avatarFile != null) {
                        val cacheKey = "author_avatar_$avatarVersion"
                        AsyncImage(
                            model = remember(avatarFile, avatarVersion) {
                                ImageRequest.Builder(context)
                                    .data(avatarFile)
                                    .memoryCacheKey(cacheKey)
                                    .apply {
                                        if (avatarVersion > 1L) {
                                            placeholderMemoryCacheKey("author_avatar_${avatarVersion - 1L}")
                                        }
                                    }
                                    .diskCachePolicy(CachePolicy.DISABLED)
                                    .crossfade(true)
                                    .build()
                            },
                            contentDescription = QingRepoConfig.AUTHOR_NAME,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Text(
                    text = QingRepoConfig.AUTHOR_NAME,
                    style = MaterialTheme.typography.titleLarge.emphasized(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalIconButton(
                    onClick = onOpenProfile,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painter = QingIcons.githubPainter(),
                        contentDescription = stringResource(R.string.about_github_profile),
                        modifier = Modifier.size(18.dp),
                    )
                }
                FilledTonalIconButton(
                    onClick = onOpenX,
                    modifier = Modifier.size(40.dp),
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

@Composable
internal fun AboutSegmentedActionRow(
    shape: RoundedCornerShape,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    // Reserves the subtitle line even while it is blank, so status text appearing/disappearing
    // (update checking) never changes the row height and shoves the cards below it.
    reserveSubtitleSpace: Boolean = false,
    showTitleBadge: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    SettingsSegmentedCard(shape = shape) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.emphasized(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (showTitleBadge) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
                        )
                    }
                }
                if (!subtitle.isNullOrBlank() || reserveSubtitleSpace) {
                    // An empty string still measures one bodySmall line (font metrics scale with
                    // the system font size), holding the row height steady while no status shows.
                    Text(
                        text = subtitle.orEmpty(),
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (trailing != null) {
                Spacer(modifier = Modifier.width(12.dp))
                trailing()
            }
        }
    }
}
