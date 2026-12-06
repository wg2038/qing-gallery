package io.github.wg2038.qinggallery.ui.toolbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.components.quickCountOf

/**
 * Primary Tools & Collections hub (Tab 3) structured as a one-screen Material 3 Expressive
 * three-tier widget grid combining core privacy/places cards, morphing polygon creation/cleanup
 * widgets, and rounded quick-collection tiles.
 */
@Composable
fun ToolsCollectionsScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenCollage: () -> Unit,
    onOpenLongStitch: () -> Unit,
    onOpenCleaner: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cards = state.quickCards
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val placesSubtitle = if (state.placesCount > 0) {
        pluralStringResource(R.plurals.toolbox_places_visited, state.placesCount, state.placesCount)
    } else {
        stringResource(R.string.toolbox_places_empty)
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 6.dp,
            bottom = navBottomPadding + 92.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(key = "core_entries_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ToolboxCoreEntryWidget(
                    title = stringResource(R.string.vault_title),
                    icon = QingIcons.Lock,
                    badgeShape = QingExpressiveShapes.cloverEmblem(),
                    badgeContainerColor = MaterialTheme.colorScheme.secondary,
                    badgeContentColor = MaterialTheme.colorScheme.onSecondary,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = onOpenLockedVault,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
                ToolboxCoreEntryWidget(
                    title = stringResource(R.string.map_places_title),
                    subtitle = placesSubtitle,
                    icon = QingIcons.Map,
                    badgeShape = QingExpressiveShapes.gem(),
                    badgeContainerColor = MaterialTheme.colorScheme.tertiary,
                    badgeContentColor = MaterialTheme.colorScheme.onTertiary,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = onOpenPlacesMap,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                )
            }
        }

        item(key = "creation_cleanup_header") {
            Text(
                text = stringResource(R.string.toolbox_section_title),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        item(key = "creation_cleanup_wall") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToolboxPolygonWidget(
                    title = stringResource(R.string.toolbox_item_collage),
                    icon = QingIcons.Collage,
                    restShape = QingExpressiveShapes.CloverWidgetShape,
                    morph = QingExpressiveShapes.CloverToCircleMorph,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = onOpenCollage,
                    modifier = Modifier.weight(1f),
                )
                ToolboxPolygonWidget(
                    title = stringResource(R.string.toolbox_item_stitch),
                    icon = QingIcons.StitchVertical,
                    restShape = QingExpressiveShapes.GemWidgetShape,
                    morph = QingExpressiveShapes.GemToCircleMorph,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = onOpenLongStitch,
                    modifier = Modifier.weight(1f),
                )
                ToolboxPolygonWidget(
                    title = stringResource(R.string.toolbox_item_cleaner),
                    icon = QingIcons.CleanCache,
                    restShape = QingExpressiveShapes.CookieNineShape,
                    morph = QingExpressiveShapes.CookieNineToCircleMorph,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    onClick = onOpenCleaner,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "quick_categories_header") {
            Text(
                text = stringResource(R.string.toolbox_quick_section_title),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        item(key = "quick_categories_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToolboxQuickCategoryWidget(
                    title = stringResource(R.string.collection_screenshots),
                    count = quickCountOf(cards, QuickCollectionType.SCREENSHOTS),
                    icon = QingIcons.Screenshot,
                    badgeShape = QingExpressiveShapes.diamond(),
                    badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    countColor = MaterialTheme.colorScheme.onSurface,
                    onClick = { onOpenQuickCollection(QuickCollectionType.SCREENSHOTS) },
                    modifier = Modifier.weight(1f),
                )
                ToolboxQuickCategoryWidget(
                    title = stringResource(R.string.collection_gifs),
                    count = quickCountOf(cards, QuickCollectionType.GIFS),
                    icon = QingIcons.Gif,
                    badgeShape = QingExpressiveShapes.sunnyBadge(),
                    badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    countColor = MaterialTheme.colorScheme.onSurface,
                    onClick = { onOpenQuickCollection(QuickCollectionType.GIFS) },
                    modifier = Modifier.weight(1f),
                )
                ToolboxQuickCategoryWidget(
                    title = stringResource(R.string.collection_trash),
                    count = quickCountOf(cards, QuickCollectionType.TRASH),
                    icon = QingIcons.Delete,
                    badgeShape = QingExpressiveShapes.softCircle(),
                    badgeContainerColor = MaterialTheme.colorScheme.errorContainer,
                    badgeContentColor = MaterialTheme.colorScheme.onErrorContainer,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    countColor = MaterialTheme.colorScheme.error,
                    onClick = { onOpenQuickCollection(QuickCollectionType.TRASH) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
