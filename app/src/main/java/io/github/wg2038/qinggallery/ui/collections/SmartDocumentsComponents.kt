package io.github.wg2038.qinggallery.ui.collections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun rememberDocumentsGridState(
    isDocumentsCollection: Boolean,
    baseItems: List<MediaItem>,
    selectedCategory: DocumentCategory?,
    aiRepository: AiRepository?,
    mediaRepository: MediaRepository?,
): Pair<List<MediaItem>, Map<DocumentCategory, Int>> {
    val ocrRecords by (aiRepository?.observeAllOcrTexts() ?: flowOf(emptyList()))
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val allIndexed by (mediaRepository?.observeAllIndexedMedia() ?: flowOf(emptyList()))
        .collectAsStateWithLifecycle(initialValue = emptyList())
    return remember(baseItems, isDocumentsCollection, allIndexed, ocrRecords, selectedCategory) {
        if (!isDocumentsCollection || aiRepository == null) {
            baseItems to emptyMap()
        } else {
            val items = DocumentCategoryFilterHelper.mergeAndFilter(
                baseDocumentItems = baseItems,
                allIndexedMedia = allIndexed,
                ocrRecords = ocrRecords,
                selectedCategory = selectedCategory,
            )
            val counts = DocumentCategoryFilterHelper.countByCategory(ocrRecords)
            items to counts
        }
    }
}

object DocumentCategoryFilterHelper {

    fun countByCategory(records: List<MediaOcrRecord>): Map<DocumentCategory, Int> {
        val counts = HashMap<DocumentCategory, Int>()
        for (r in records) {
            if (r.documentCategory != DocumentCategory.NONE) {
                counts[r.documentCategory] = (counts[r.documentCategory] ?: 0) + 1
            }
        }
        return counts
    }

    fun mergeAndFilter(
        baseDocumentItems: List<MediaItem>,
        allIndexedMedia: List<MediaItem>,
        ocrRecords: List<MediaOcrRecord>,
        selectedCategory: DocumentCategory?,
    ): List<MediaItem> {
        val activeById = allIndexedMedia.filter { !it.isTrashed }.associateBy { it.id }
        if (selectedCategory != null) {
            return ocrRecords
                .asSequence()
                .filter { it.documentCategory == selectedCategory }
                .mapNotNull { activeById[it.mediaId] }
                .sortedByDescending { it.effectiveDateMillis }
                .toList()
        }

        val combined = LinkedHashMap<Long, MediaItem>()
        baseDocumentItems.forEach { combined[it.id] = it }
        ocrRecords.forEach { record ->
            if (record.documentCategory != DocumentCategory.NONE) {
                activeById[record.mediaId]?.let { combined[it.id] = it }
            }
        }
        return combined.values.sortedByDescending { it.effectiveDateMillis }
    }
}

@Composable
internal fun DocumentCategoryFilterStrip(
    selectedCategory: DocumentCategory?,
    categoryCounts: Map<DocumentCategory, Int>,
    onSelectCategory: (DocumentCategory?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val orderedCategories = listOf(
        DocumentCategory.BILL_RECEIPT,
        DocumentCategory.INVOICE,
        DocumentCategory.COURIER,
        DocumentCategory.ID_CARD,
        DocumentCategory.CHAT_SCREENSHOT,
        DocumentCategory.NOTES_PPT,
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        item(key = "doc_all") {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { onSelectCategory(null) },
                label = { Text(stringResource(R.string.doc_cat_all)) },
                shape = QingShapeTokens.Pill,
            )
        }
        items(orderedCategories, key = { it.name }) { cat ->
            val count = categoryCounts[cat] ?: 0
            val label = stringResource(documentCategoryLabelRes(cat))
            FilterChip(
                selected = selectedCategory == cat,
                onClick = { onSelectCategory(cat) },
                label = { Text(if (count > 0) "$label ($count)" else label) },
                shape = QingShapeTokens.Pill,
            )
        }
    }
}

internal fun documentCategoryLabelRes(category: DocumentCategory): Int = when (category) {
    DocumentCategory.BILL_RECEIPT -> R.string.doc_cat_bill
    DocumentCategory.INVOICE -> R.string.doc_cat_invoice
    DocumentCategory.COURIER -> R.string.doc_cat_courier
    DocumentCategory.ID_CARD -> R.string.doc_cat_id
    DocumentCategory.CHAT_SCREENSHOT -> R.string.doc_cat_chat
    DocumentCategory.NOTES_PPT -> R.string.doc_cat_notes
    DocumentCategory.NONE -> R.string.doc_cat_all
}
