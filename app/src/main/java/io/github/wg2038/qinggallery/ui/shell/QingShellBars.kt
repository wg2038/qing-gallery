package io.github.wg2038.qinggallery.ui.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.qingSpringPress
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.GridDensityMode

@Composable
fun QingMainTopBar(
    activeTab: QingMainTab,
    densityMode: GridDensityMode,
    onCycleDensityClick: () -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(activeTab.heroTitleRes),
            style = QingTextStyles.mainScreenTitle(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (activeTab == QingMainTab.PHOTOS) {
            val densitySwitchDesc = stringResource(R.string.timeline_density_switch)
            Surface(
                shape = QingShapeTokens.Pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(end = 6.dp)
                    .clip(QingShapeTokens.Pill)
                    .semantics { contentDescription = densitySwitchDesc }
                    .qingSpringPress(role = Role.Button, onClick = onCycleDensityClick),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = QingIcons.GridView,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${densityMode.columns}×",
                        style = QingTextStyles.navCapsuleLabel().tabularNumbers(),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        FilledTonalIconButton(onClick = onSearchClick) {
            Icon(
                imageVector = QingIcons.Search,
                contentDescription = stringResource(R.string.action_search),
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        FilledTonalIconButton(onClick = onSettingsClick) {
            Icon(
                imageVector = QingIcons.Settings,
                contentDescription = stringResource(R.string.action_settings),
            )
        }
    }
}

@Composable
fun QingFloatingNavBar(
    selectedTab: QingMainTab,
    onTabSelected: (QingMainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = QingShapeTokens.FloatingNavBar,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QingMainTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val pillColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0f)
                    },
                    animationSpec = QingMotionTokens.effectsDefault(),
                    label = "nav_pill_color",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = QingMotionTokens.effectsDefault(),
                    label = "nav_content_color",
                )

                Surface(
                    shape = QingShapeTokens.Pill,
                    color = pillColor,
                    contentColor = contentColor,
                    modifier = Modifier
                        .clip(QingShapeTokens.Pill)
                        .qingSpringPress(
                            pressedScale = 0.94f,
                            role = Role.Tab,
                            onClick = { onTabSelected(tab) },
                        ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = stringResource(tab.labelRes),
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(tab.labelRes),
                            style = QingTextStyles.navCapsuleLabel(),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
