package io.github.wg2038.qinggallery.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingTextStyles
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType

/**
 * Dedicated standalone Search route accessible from the Top Bar of every primary tab,
 * supporting filenames, albums, Places, EXIF parameters, and natural dates.
 */
@Composable
fun SearchRouteScreen(
    viewModel: SearchViewModel,
    onNavigateBack: () -> Unit,
    onOpenMediaViewer: (Long) -> Unit,
    onOpenCategory: (QuickCollectionType) -> Unit,
    onOpenFolder: (AlbumBucket) -> Unit,
    onOpenSearchPreset: (String) -> Unit,
    onOpenPlacesMap: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                    text = stringResource(R.string.nav_search),
                    style = QingTextStyles.mainScreenTitle(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                ),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SearchScreen(
                    viewModel = viewModel,
                    onOpenMediaViewer = onOpenMediaViewer,
                    onOpenCategory = onOpenCategory,
                    onOpenFolder = onOpenFolder,
                    onOpenSearchPreset = onOpenSearchPreset,
                    onOpenPlacesMap = onOpenPlacesMap,
                )
            }
        }
    }
}
