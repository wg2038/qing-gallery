package io.github.wg2038.qinggallery.ui.toolbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.components.BentoCompactTileCard
import io.github.wg2038.qinggallery.ui.components.BentoHeroTileCard
import io.github.wg2038.qinggallery.ui.components.BentoTileSpec
import io.github.wg2038.qinggallery.ui.components.quickCountOf

/**
 * Primary Tools & Collections hub (Tab 3) combining M3E Bento smart discovery tiles,
 * Locked Folder, AI People/Places/Documents shortcuts, and Creative & Cleanup Toolbox.
 */
@Composable
fun ToolsCollectionsScreen(
    viewModel: CollectionsViewModel,
    onOpenQuickCollection: (QuickCollectionType) -> Unit,
    onOpenLockedVault: () -> Unit,
    onOpenPlacesMap: () -> Unit,
    onOpenPeopleDirectory: () -> Unit,
    onOpenImageEditor: () -> Unit,
    onOpenVideoEditor: () -> Unit,
    onOpenCollage: () -> Unit,
    onOpenLongStitch: () -> Unit,
    onOpenCleaner: () -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cards = state.quickCards
    val navBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = navBottomPadding + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(key = "search_shortcut_banner") {
            SearchLauncherHeroBanner(onOpenSearch = onOpenSearch)
        }

        item(key = "quick_collections_header") {
            Text(
                text = stringResource(R.string.toolbox_quick_section_title),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        item(key = "locked_vault_hero") {
            BentoHeroTileCard(
                spec = BentoTileSpec(
                    title = stringResource(R.string.vault_title),
                    subtitle = stringResource(R.string.vault_entry_desc),
                    icon = QingIcons.Lock,
                    badgeShape = QingExpressiveShapes.cloverEmblem(),
                    badgeContainerColor = MaterialTheme.colorScheme.secondary,
                    badgeContentColor = MaterialTheme.colorScheme.onSecondary,
                    cardContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    cardContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = onOpenLockedVault,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item(key = "smart_discovery_row_1") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.people_title),
                        subtitle = stringResource(R.string.people_entry_desc),
                        icon = QingIcons.People,
                        badgeShape = QingExpressiveShapes.softCircle(),
                        badgeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenPeopleDirectory,
                    ),
                    modifier = Modifier.weight(1f),
                )
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.map_places_title),
                        subtitle = stringResource(R.string.map_entry_desc),
                        icon = QingIcons.Map,
                        badgeShape = QingExpressiveShapes.gem(),
                        badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenPlacesMap,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "smart_discovery_row_2") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_screenshots),
                        count = quickCountOf(cards, QuickCollectionType.SCREENSHOTS),
                        icon = QingIcons.Screenshot,
                        badgeShape = QingExpressiveShapes.diamond(),
                        badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = { onOpenQuickCollection(QuickCollectionType.SCREENSHOTS) },
                    ),
                    modifier = Modifier.weight(1f),
                )
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_documents),
                        count = quickCountOf(cards, QuickCollectionType.DOCUMENTS),
                        icon = QingIcons.Document,
                        badgeShape = QingExpressiveShapes.cookieNine(),
                        badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = { onOpenQuickCollection(QuickCollectionType.DOCUMENTS) },
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "smart_discovery_row_3") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_gifs),
                        count = quickCountOf(cards, QuickCollectionType.GIFS),
                        icon = QingIcons.Gif,
                        badgeShape = QingExpressiveShapes.sunnyBadge(),
                        badgeContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        badgeContentColor = MaterialTheme.colorScheme.onSurface,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = { onOpenQuickCollection(QuickCollectionType.GIFS) },
                    ),
                    modifier = Modifier.weight(1f),
                )
                BentoCompactTileCard(
                    spec = BentoTileSpec(
                        title = stringResource(R.string.collection_trash),
                        count = quickCountOf(cards, QuickCollectionType.TRASH),
                        icon = QingIcons.Delete,
                        badgeShape = QingExpressiveShapes.softCircle(),
                        badgeContainerColor = MaterialTheme.colorScheme.errorContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onErrorContainer,
                        cardContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        cardContentColor = MaterialTheme.colorScheme.onSurface,
                        onClick = { onOpenQuickCollection(QuickCollectionType.TRASH) },
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item(key = "toolbox_header") {
            Text(
                text = stringResource(R.string.toolbox_section_title),
                style = MaterialTheme.typography.titleMedium.emphasized(),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        item(key = "toolbox_segmented_card") {
            SegmentedToolboxGroupCard(
                items = listOf(
                    BentoTileSpec(
                        title = stringResource(R.string.toolbox_item_editor),
                        subtitle = stringResource(R.string.toolbox_item_editor_desc),
                        icon = QingIcons.Edit,
                        badgeShape = QingExpressiveShapes.cloverEmblem(),
                        badgeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        cardContainerColor = Color.Transparent,
                        cardContentColor = Color.Transparent,
                        onClick = onOpenImageEditor,
                    ),
                    BentoTileSpec(
                        title = stringResource(R.string.toolbox_item_video),
                        subtitle = stringResource(R.string.toolbox_item_video_desc),
                        icon = QingIcons.Trim,
                        badgeShape = QingExpressiveShapes.cookieNine(),
                        badgeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        cardContainerColor = Color.Transparent,
                        cardContentColor = Color.Transparent,
                        onClick = onOpenVideoEditor,
                    ),
                    BentoTileSpec(
                        title = stringResource(R.string.toolbox_item_collage),
                        subtitle = stringResource(R.string.toolbox_item_collage_desc),
                        icon = QingIcons.Collage,
                        badgeShape = QingExpressiveShapes.sunnyBadge(),
                        badgeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        cardContainerColor = Color.Transparent,
                        cardContentColor = Color.Transparent,
                        onClick = onOpenCollage,
                    ),
                    BentoTileSpec(
                        title = stringResource(R.string.toolbox_item_stitch),
                        subtitle = stringResource(R.string.toolbox_item_stitch_desc),
                        icon = QingIcons.StitchVertical,
                        badgeShape = QingExpressiveShapes.gem(),
                        badgeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        cardContainerColor = Color.Transparent,
                        cardContentColor = Color.Transparent,
                        onClick = onOpenLongStitch,
                    ),
                    BentoTileSpec(
                        title = stringResource(R.string.toolbox_item_cleaner),
                        subtitle = stringResource(R.string.toolbox_item_cleaner_desc),
                        icon = QingIcons.CleanCache,
                        badgeShape = QingExpressiveShapes.softCircle(),
                        badgeContainerColor = MaterialTheme.colorScheme.errorContainer,
                        badgeContentColor = MaterialTheme.colorScheme.onErrorContainer,
                        cardContainerColor = Color.Transparent,
                        cardContentColor = Color.Transparent,
                        onClick = onOpenCleaner,
                    ),
                ),
            )
        }
    }
}
