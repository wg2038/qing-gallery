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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingExpressiveLoadingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.update.UpdateLogEntries
import io.github.wg2038.qinggallery.ui.settings.edgeToEdgeListPadding

/**
 * Vertical M3E release changelog and live GitHub Commits timeline screen with local cache fallback.
 */
@Composable
fun UpdateLogScreen(
    viewModel: UpdateLogViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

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
                Text(
                    text = stringResource(R.string.updatelog_title),
                    style = QingTextStyles.mainScreenTitle(),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (state.isLoadingCommits || state.isLoadingReleases) {
                    QingExpressiveLoadingIndicator(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(24.dp),
                    )
                } else {
                    IconButton(onClick = { viewModel.onIntent(UpdateLogIntent.RefreshClicked) }) {
                        Icon(
                            imageVector = QingIcons.Refresh,
                            contentDescription = stringResource(R.string.updatelog_refresh),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = edgeToEdgeListPadding(innerPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
        ) {
            item(key = "header_gradient_card") {
                UpdateLogGradientHeaderCard()
            }

            item(key = "tab_selector") {
                val tabs = listOf(
                    UpdateLogTab.MILESTONES to R.string.updatelog_tab_milestones,
                    UpdateLogTab.COMMITS to R.string.updatelog_tab_commits,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    tabs.forEachIndexed { idx, (tab, labelRes) ->
                        val isTabSelected = state.selectedTab == tab
                        SegmentedButton(
                            selected = isTabSelected,
                            onClick = { viewModel.onIntent(UpdateLogIntent.TabSelected(tab)) },
                            shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isTabSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                            )
                        }
                    }
                }
            }

            if (state.selectedTab == UpdateLogTab.COMMITS && (state.isUsingCache || state.errorMessage != null)) {
                item(key = "cache_or_error_notice") {
                    Surface(
                        shape = QingShapeTokens.ThumbnailChip,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (state.errorMessage != null && state.commits.isEmpty()) {
                                stringResource(R.string.updatelog_error_banner, state.errorMessage.orEmpty())
                            } else {
                                stringResource(R.string.updatelog_cached_banner)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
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
