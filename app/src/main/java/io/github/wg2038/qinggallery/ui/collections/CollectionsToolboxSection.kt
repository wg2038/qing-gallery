package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingExpressiveShapes
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized

@Composable
internal fun CreativeToolboxStrip(
    onOpenImageEditor: () -> Unit,
    onOpenVideoEditor: () -> Unit,
    onOpenCollage: () -> Unit,
    onOpenLongStitch: () -> Unit,
    onOpenCleaner: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.toolbox_section_title),
            style = MaterialTheme.typography.titleMedium.emphasized(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val items = listOf(
                Triple(R.string.toolbox_item_editor, QingIcons.Edit, onOpenImageEditor),
                Triple(R.string.toolbox_item_video, QingIcons.Trim, onOpenVideoEditor),
                Triple(R.string.toolbox_item_collage, QingIcons.Collage, onOpenCollage),
                Triple(R.string.toolbox_item_stitch, QingIcons.StitchVertical, onOpenLongStitch),
                Triple(R.string.toolbox_item_cleaner, QingIcons.CleanCache, onOpenCleaner),
            )
            items(items) { (labelRes, icon, onClick) ->
                Surface(
                    shape = QingShapeTokens.AlbumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .clip(QingShapeTokens.AlbumCard)
                        .clickable(onClick = onClick),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Surface(
                            shape = QingExpressiveShapes.cloverEmblem(),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelMedium.emphasized(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}
