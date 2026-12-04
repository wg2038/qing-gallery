package io.github.wg2038.qinggallery.ui.viewer.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.ui.collections.documentCategoryLabelRes
import kotlinx.coroutines.launch

@Composable
fun ViewerOcrCard(
    media: MediaItem,
    aiRepository: AiRepository,
    onCopyRecognizedText: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ocrRecord by aiRepository.observeOcrRecord(media.id).collectAsStateWithLifecycle(initialValue = null)
    var isScanningNow by remember(media.id) { mutableStateOf(false) }

    Surface(
        shape = QingShapeTokens.AlbumCard,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = QingIcons.ScanText,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.viewer_ocr_section),
                    style = MaterialTheme.typography.titleSmall.emphasized(),
                    modifier = Modifier.weight(1f),
                )
                val category = ocrRecord?.documentCategory
                if (category != null && category != DocumentCategory.NONE) {
                    Surface(
                        shape = QingShapeTokens.Pill,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(documentCategoryLabelRes(category)),
                            style = MaterialTheme.typography.labelSmall.emphasized(),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                val text = ocrRecord?.recognizedText.orEmpty()
                if (text.isNotBlank()) {
                    IconButton(onClick = { onCopyRecognizedText(text) }) {
                        Icon(
                            imageVector = QingIcons.Copy,
                            contentDescription = stringResource(R.string.viewer_ocr_copy),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            val recognized = ocrRecord?.recognizedText.orEmpty()
            when {
                isScanningNow -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.viewer_ocr_scanning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                recognized.isNotBlank() -> {
                    Text(
                        text = recognized,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    OutlinedButton(
                        onClick = {
                            isScanningNow = true
                            scope.launch {
                                aiRepository.indexSingleMediaOcr(media)
                                isScanningNow = false
                            }
                        },
                    ) {
                        Icon(QingIcons.ScanText, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(
                                if (ocrRecord == null) R.string.viewer_ocr_recognize_btn else R.string.viewer_ocr_no_text,
                            ),
                        )
                    }
                }
            }
        }
    }
}
