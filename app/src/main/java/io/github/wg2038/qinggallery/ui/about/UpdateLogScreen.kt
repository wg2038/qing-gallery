@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.update.UpdateLogEntries
import io.github.wg2038.qinggallery.ui.settings.edgeToEdgeListPadding

/**
 * Vertical M3E release changelog and live GitHub Commits timeline screen with local cache fallback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateLogScreen(
    viewModel: UpdateLogViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isRefreshing = state.isLoadingCommits || state.isLoadingReleases
    val pullState = rememberPullToRefreshState()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = QingIcons.Back,
                        contentDescription = stringResource(R.string.viewer_back),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                val titleStyle = QingTextStyles.mainScreenTitle()
                Text(
                    text = stringResource(R.string.updatelog_title),
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = 20.sp,
                        maxFontSize = titleStyle.fontSize,
                        stepSize = 1.sp,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.onIntent(UpdateLogIntent.RefreshClicked) },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            // The official M3E morphing silhouette grows out of the pull distance instead of
            // appearing as a separate circular progress ring.
            indicator = {
                val pullProgress = if (isRefreshing) 1f else pullState.distanceFraction
                if (pullProgress > 0.01f) {
                    QingMorphingIndicator(
                        modifier = Modifier
                            .size(34.dp)
                            .align(Alignment.TopCenter)
                            .graphicsLayer {
                                val scaled = 0.4f + 0.6f * pullProgress.coerceIn(0f, 1f)
                                scaleX = scaled
                                scaleY = scaled
                                alpha = pullProgress.coerceIn(0f, 1f)
                                translationY = size.height * 0.35f
                            },
                    )
                }
            },
        ) {
            LazyColumn(
                contentPadding = edgeToEdgeListPadding(innerPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header_gradient_card") {
                    UpdateLogGradientHeaderCard(
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }

                item(key = "tab_selector") {
                    UpdateLogTabSelector(
                        selectedTab = state.selectedTab,
                        onTabSelected = { tab ->
                            viewModel.onIntent(UpdateLogIntent.TabSelected(tab))
                        },
                    )
                }

                when (state.selectedTab) {
                    UpdateLogTab.MILESTONES -> {
                        if (state.releases.isNotEmpty()) {
                            item(key = "github_releases_section") {
                                Text(
                                    text = stringResource(R.string.updatelog_github_releases_header),
                                    style = MaterialTheme.typography.labelLarge.emphasized(),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            itemsIndexed(
                                items = state.releases,
                                key = { _, r -> "gh_rel_${r.tagName}" },
                            ) { idx, rel ->
                                TimelineNodeCard(
                                    index = idx,
                                    badgeText = rel.tagName,
                                    dateText = rel.publishedAtIso.take(10),
                                    title = rel.name,
                                    body = rel.body.ifBlank { stringResource(R.string.update_dialog_no_notes) },
                                    isHighlightedNode = idx == 0,
                                    showBottomConnector = idx < state.releases.lastIndex,
                                    onClick = if (rel.htmlUrl.isNotBlank()) {
                                        { openUrlExternal(context, rel.htmlUrl) }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        item(key = "builtin_milestones_header") {
                            Text(
                                text = stringResource(R.string.updatelog_builtin_header),
                                style = MaterialTheme.typography.labelLarge.emphasized(),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }

                        itemsIndexed(
                            items = UpdateLogEntries.builtinEntries,
                            key = { _, e -> "builtin_${e.version}_${e.titleRes}" },
                        ) { idx, entry ->
                            TimelineNodeCard(
                                index = idx,
                                badgeText = entry.version,
                                dateText = entry.dateLabel,
                                title = stringResource(entry.titleRes),
                                body = stringResource(entry.summaryRes),
                                isHighlightedNode = idx == 0,
                                showBottomConnector = idx < UpdateLogEntries.builtinEntries.lastIndex,
                            )
                        }
                    }

                    UpdateLogTab.COMMITS -> {
                        if (state.commits.isEmpty() && !state.isLoadingCommits) {
                            item(key = "commits_empty") {
                                Surface(
                                    shape = QingShapeTokens.AlbumCard,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.updatelog_commits_empty),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(18.dp),
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = state.commits,
                                key = { _, commit -> commit.sha },
                            ) { idx, commit ->
                                TimelineNodeCard(
                                    index = idx,
                                    badgeText = commit.shortSha,
                                    dateText = commit.dateIso.take(10),
                                    title = commit.title,
                                    body = buildString {
                                        append(commit.authorLogin)
                                        if (commit.body.isNotBlank()) {
                                            append(" · ")
                                            append(commit.body)
                                        }
                                    },
                                    isHighlightedNode = idx == 0,
                                    showBottomConnector = idx < state.commits.lastIndex,
                                    monospaceBadge = true,
                                    onClick = { openUrlExternal(context, commit.htmlUrl) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
