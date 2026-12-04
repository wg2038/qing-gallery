package io.github.wg2038.qinggallery.domain.usecase

import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import java.util.Locale

/**
 * Pure bilingual (Chinese-first + English) rule classifier mapping recognized OCR text
 * into structured personal document categories with zero cloud dependency.
 */
object ChineseDocumentClassifier {

    private val invoiceStrongTerms = listOf(
        "发票代码", "发票号码", "电子普通发票", "增值税", "价税合计", "校验码",
        "销售方", "购买方", "国家税务总局", "开票日期", "税率", "税额", "invoice", "tax id",
    )

    private val idStrongTerms = listOf(
        "居民身份证", "公民身份号码", "签发机关", "有效期限", "中华人民共和国护照",
        "机动车驾驶证", "准驾车型", "统一社会信用代码", "出生日期", "社会保障卡",
        "passport", "identity card", "driver license", "license no",
    )

    private val courierStrongTerms = listOf(
        "取件码", "运单号", "快递单号", "顺丰速运", "中通快递", "圆通速递", "韵达快递",
        "申通快递", "极兔速递", "菜鸟驿站", "丰巢", "快递柜", "已揽收", "派件中",
        "签收", "寄件人", "收件人", "tracking number", "waybill",
    )

    private val billStrongTerms = listOf(
        "支付成功", "微信支付", "支付宝", "实付款", "实付金额", "账单详情", "交易单号",
        "商户单号", "收款方", "订单编号", "外卖订单", "美团", "饿了么", "收银台",
        "小计", "找零", "刷卡", "总计", "receipt", "subtotal", "total amount", "payment successful",
    )

    private val chatUiTerms = listOf(
        "对方正在输入", "语音通话", "视频通话", "撤回了一条消息", "按住说话",
        "朋友圈", "聊天记录", "群聊", "昨天", "回复", "引用",
    )

    private val notesTerms = listOf(
        "会议纪要", "待办事项", "注意事项", "知识点", "重点总结", "目录",
        "参考文献", "第一章", "第二章", "lecture", "summary", "notes", "todo", "abstract",
    )

    private val timeStampRegex = Regex("""\b([01]?\d|2[0-3]):[0-5]\d\b""")

    fun classify(
        recognizedText: String,
        aspectRatio: Float = 0f,
        relativePath: String = "",
        displayName: String = "",
    ): DocumentCategory {
        val normalized = recognizedText.trim()
        if (normalized.length < 4) return DocumentCategory.NONE
        val lower = normalized.lowercase(Locale.ROOT)

        val invoiceHits = countHits(lower, invoiceStrongTerms)
        if (invoiceHits >= 2 || (invoiceHits >= 1 && (lower.contains("发票") || lower.contains("tax")))) {
            return DocumentCategory.INVOICE
        }

        val idHits = countHits(lower, idStrongTerms)
        if (idHits >= 2 || lower.contains("公民身份号码") || lower.contains("居民身份证")) {
            return DocumentCategory.ID_CARD
        }

        val courierHits = countHits(lower, courierStrongTerms)
        if (courierHits >= 2 || lower.contains("取件码") || lower.contains("运单号")) {
            return DocumentCategory.COURIER
        }

        val billHits = countHits(lower, billStrongTerms)
        if (billHits >= 2 || (billHits >= 1 && (lower.contains("¥") || lower.contains("￥") || lower.contains("订单")))) {
            return DocumentCategory.BILL_RECEIPT
        }

        val chatHits = countHits(lower, chatUiTerms)
        val hasTimeMatches = timeStampRegex.findAll(normalized).count() >= 2
        val isTallScreenshot = (aspectRatio in 0.25f..0.62f) ||
            relativePath.lowercase(Locale.ROOT).contains("screenshot") ||
            displayName.lowercase(Locale.ROOT).contains("screenshot")
        if (chatHits >= 2 || (chatHits >= 1 && hasTimeMatches) || (isTallScreenshot && hasTimeMatches && normalized.lines().size >= 5)) {
            return DocumentCategory.CHAT_SCREENSHOT
        }

        val notesHits = countHits(lower, notesTerms)
        if (notesHits >= 1 || normalized.length >= 90) {
            return DocumentCategory.NOTES_PPT
        }

        return DocumentCategory.NONE
    }

    private fun countHits(haystackLower: String, needles: List<String>): Int {
        var count = 0
        for (needle in needles) {
            if (haystackLower.contains(needle)) count++
        }
        return count
    }
}
