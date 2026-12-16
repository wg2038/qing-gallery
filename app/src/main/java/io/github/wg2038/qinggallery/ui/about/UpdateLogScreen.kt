@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.ui.settings.edgeToEdgeListPadding
import java.time.OffsetDateTime
import java.time.ZoneId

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
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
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
            }
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.onIntent(UpdateLogIntent.RefreshClicked) },
            state = pullState,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding()),
            // No dropping indicator: pull-to-refresh keeps its gesture, and the morphing
            // indicator fades in place at the header card title instead (see UpdateLogComponents).
            indicator = {},
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
            LazyColumn(
                contentPadding = edgeToEdgeListPadding(innerPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
            ) {
                item(key = "header_gradient_card") {
                    UpdateLogGradientHeaderCard(
                        modifier = Modifier.padding(bottom = 4.dp),
                        isLoading = isRefreshing,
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
                                    badgeText = formatSoftwareVersionLabel(rel.tagName),
                                    dateText = formatGitHubDateLocal(rel.publishedAtIso),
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

                        if (state.releases.isEmpty() && !state.isLoadingReleases) {
                            item(key = "releases_coming_soon") {
                                Surface(
                                    shape = QingShapeTokens.AlbumCard,
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(R.string.updatelog_coming_soon),
                                        style = MaterialTheme.typography.titleMedium.emphasized(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 28.dp, horizontal = 18.dp),
                                    )
                                }
                            }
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
                                    dateText = formatGitHubDateLocal(commit.dateIso),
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
}

/** Formats GitHub's UTC ISO timestamps as a calendar date in the user's current timezone. */
internal fun formatGitHubDateLocal(
    iso: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (iso.isBlank()) return ""
    return runCatching {
        OffsetDateTime.parse(iso)
            .atZoneSameInstant(zoneId)
            .toLocalDate()
            .toString()
    }.getOrElse { iso.take(10) }
}
