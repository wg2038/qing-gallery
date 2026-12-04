package io.github.wg2038.qinggallery.ui.viewer.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.print.PrintHelper
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.exif.ExifStripper
import io.github.wg2038.qinggallery.domain.model.MediaItem
import kotlinx.coroutines.withContext

/**
 * Pre-share M3E bottom sheet giving users explicit control over stripping GPS coordinates
 * and camera/device EXIF metadata before sharing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharePrivacyBottomSheet(
    stripMetadata: Boolean,
    onStripToggleChanged: (Boolean) -> Unit,
    onConfirmShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = QingShapeTokens.SheetTop,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.share_privacy_title),
                style = MaterialTheme.typography.headlineSmall.emphasized(),
            )

            Surface(
                shape = QingShapeTokens.AlbumCard,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = QingIcons.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.share_strip_exif_label),
                            style = MaterialTheme.typography.titleSmall.emphasized(),
                        )
                        Text(
                            text = stringResource(R.string.share_strip_exif_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = stripMetadata,
                        onCheckedChange = onStripToggleChanged,
                    )
                }
            }

            Button(
                onClick = onConfirmShare,
                shape = QingShapeTokens.Pill,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Icon(QingIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.share_continue_action),
                    style = MaterialTheme.typography.labelLarge.emphasized(),
                )
            }
        }
    }
}

object ViewerSystemActions {

    suspend fun copyImageToClipboard(
        context: Context,
        item: MediaItem,
        dispatchers: DispatcherProvider,
    ): Boolean {
        val clipUri = ExifStripper.createClipboardImageUri(context, item, dispatchers) ?: return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(
            ClipData.newUri(context.contentResolver, item.displayName, clipUri),
        )
        return true
    }

    suspend fun printImage(
        context: Context,
        item: MediaItem,
        dispatchers: DispatcherProvider,
    ): Boolean {
        if (!PrintHelper.systemSupportsPrint()) return false
        val bitmap = withContext(dispatchers.io) {
            runCatching {
                context.contentResolver.openInputStream(item.contentUri.toUri())?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        } ?: return false

        val helper = PrintHelper(context).apply {
            scaleMode = PrintHelper.SCALE_MODE_FIT
        }
        helper.printBitmap(item.displayName, bitmap)
        return true
    }
}
