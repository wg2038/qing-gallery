package io.github.wg2038.qinggallery.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.photos.components.MediaGridTile

/**
 * Offline multi-dimensional Search screen with M3E DockedSearchBar, live suggestions,
 * local category pills, Geocoder place cards, quick dates, and FTS5 + structured results.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onOpenMediaViewer: (Long) -> Unit,
    onOpenCategory: (QuickCollectionType) -> Unit,
    onOpenPlacesMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize()) {
        val isSuggestionsExpanded = state.isSearchActive && state.suggestions.isNotEmpty()
        DockedSearchBar(
            inputField = {
                SearchBarDefaults.InputField(
                    query = state.query,
                    onQueryChange = { viewModel.onIntent(SearchIntent.QueryChanged(it)) },
                    onSearch = { viewModel.onIntent(SearchIntent.QuerySubmitted(it)) },
                    expanded = isSuggestionsExpanded,
                    onExpandedChange = { viewModel.onIntent(SearchIntent.ActiveChanged(it)) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        Icon(imageVector = QingIcons.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (state.hasQuery) {
                            IconButton(onClick = { viewModel.onIntent(SearchIntent.ClearQuery) }) {
                                Icon(imageVector = QingIcons.Close, contentDescription = null)
                            }
                        }
                    },
                )
            },
            expanded = isSuggestionsExpanded,
            onExpandedChange = { viewModel.onIntent(SearchIntent.ActiveChanged(it)) },
            shape = if (isSuggestionsExpanded) QingShapeTokens.HeroMemoryCard else QingShapeTokens.SearchBar,
            colors = SearchBarDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            LazyColumn {
                items(
                    items = state.suggestions,
                    key = { suggestion -> suggestion },
                ) { suggestion ->
                    ListItem(
                        headlineContent = { Text(suggestion) },
                        leadingContent = {
                            Icon(imageVector = QingIcons.History, contentDescription = null)
                        },
                        modifier = Modifier.clickable {
                            viewModel.onIntent(SearchIntent.ApplyPresetQuery(suggestion))
                        },
                    )
                }
            }
        }

        if (state.hasQuery) {
            SearchResultsGrid(
                state = state,
                onOpenMediaViewer = onOpenMediaViewer,
            )
        } else {
            SearchDiscoveryContent(
                state = state,
                onLocationClick = { label ->
                    viewModel.onIntent(SearchIntent.ApplyPresetQuery(label))
                },
                onOpenPlacesMap = onOpenPlacesMap,
                onCategoryClick = onOpenCategory,
                onPresetQueryClick = { query ->
                    viewModel.onIntent(SearchIntent.ApplyPresetQuery(query))
                },
                onFolderClick = { album ->
                    viewModel.onIntent(SearchIntent.SelectBucketFilter(album.bucketId, album.bucketName))
                },
            )
        }
    }
}

@Composable
private fun SearchResultsGrid(
    state: SearchUiState,
    onOpenMediaViewer: (Long) -> Unit,
) {
    if (state.results.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.search_no_results_title),
                style = MaterialTheme.typography.titleLarge.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.search_no_results_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(bottom = navBottomPadding + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(
            key = "search_results_header",
            span = { GridItemSpan(3) },
        ) {
            Text(
                text = pluralStringResource(R.plurals.search_results_count, state.results.size, state.results.size),
                style = MaterialTheme.typography.labelLarge.emphasized().tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }

        items(
            items = state.results,
            key = { it.id },
        ) { media ->
            MediaGridTile(
                media = media,
                isSelectionMode = false,
                isSelected = false,
                compactMode = false,
                onClick = { onOpenMediaViewer(media.id) },
            )
        }
    }
}
