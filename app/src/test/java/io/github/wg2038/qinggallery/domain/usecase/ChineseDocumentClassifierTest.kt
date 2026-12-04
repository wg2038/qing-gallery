package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.ui.collections.DocumentCategoryFilterHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class ChineseDocumentClassifierTest {

    @Test
    fun `classifies chinese invoices receipts couriers ids chats and notes accurately`() {
        assertEquals(
            DocumentCategory.INVOICE,
            ChineseDocumentClassifier.classify("上海增值税电子普通发票 发票代码：031002300111 价税合计 ¥280.00"),
        )
        assertEquals(
            DocumentCategory.BILL_RECEIPT,
            ChineseDocumentClassifier.classify("美团外卖 支付成功 实付金额 ¥34.50 订单编号 8841223"),
        )
        assertEquals(
            DocumentCategory.COURIER,
            ChineseDocumentClassifier.classify("菜鸟驿站 取件码 12-3-4099 顺丰速运 运单号 SF123456"),
        )
        assertEquals(
            DocumentCategory.ID_CARD,
            ChineseDocumentClassifier.classify("中华人民共和国居民身份证 公民身份号码 330106199501010011 签发机关 杭州市公安局"),
        )
        assertEquals(
            DocumentCategory.CHAT_SCREENSHOT,
            ChineseDocumentClassifier.classify("群聊\n14:22 对方正在输入\n昨天 21:05 记得明天开会", aspectRatio = 0.45f),
        )
        assertEquals(
            DocumentCategory.NOTES_PPT,
            ChineseDocumentClassifier.classify("第三季度产品架构评审 会议纪要与待办事项清单：\n1. 完成本地相册离线识别能力"),
        )
        assertEquals(
            DocumentCategory.NONE,
            ChineseDocumentClassifier.classify("Hi"),
        )
    }

    @Test
    fun `document category filter helper merges folder items with classified OCR photos`() {
        val baseDoc = MediaItem(
            id = 1L,
            contentUri = "content://1",
            displayName = "scan.jpg",
            mimeType = "image/jpeg",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = 1000L,
            dateAddedSeconds = 1L,
            dateModifiedSeconds = 1L,
            sizeBytes = 100L,
            width = 1000,
            height = 1000,
            durationMillis = 0L,
            bucketId = 10L,
            bucketName = "Documents",
            relativePath = "Documents/",
            isFavorite = false,
            isTrashed = false,
        )
        val invoicePhoto = baseDoc.copy(id = 2L, bucketName = "Camera", relativePath = "DCIM/Camera/")
        val ocr = MediaOcrRecord(
            mediaId = 2L,
            recognizedText = "增值税电子普通发票",
            documentCategory = DocumentCategory.INVOICE,
            ocrStatus = MediaOcrRecord.STATUS_HAS_TEXT,
            updatedAtMillis = 2000L,
        )

        val allMerged = DocumentCategoryFilterHelper.mergeAndFilter(
            baseDocumentItems = listOf(baseDoc),
            allIndexedMedia = listOf(baseDoc, invoicePhoto),
            ocrRecords = listOf(ocr),
            selectedCategory = null,
        )
        assertEquals(listOf(baseDoc.id, invoicePhoto.id), allMerged.map { it.id })

        val onlyInvoices = DocumentCategoryFilterHelper.mergeAndFilter(
            baseDocumentItems = listOf(baseDoc),
            allIndexedMedia = listOf(baseDoc, invoicePhoto),
            ocrRecords = listOf(ocr),
            selectedCategory = DocumentCategory.INVOICE,
        )
        assertEquals(listOf(2L), onlyInvoices.map { it.id })
    }
}
