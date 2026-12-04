package io.github.wg2038.qinggallery.domain.model

enum class DocumentCategory {
    NONE,
    BILL_RECEIPT,
    INVOICE,
    COURIER,
    ID_CARD,
    CHAT_SCREENSHOT,
    NOTES_PPT,
    ;

    companion object {
        fun fromStorage(raw: String?): DocumentCategory =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

data class MediaOcrRecord(
    val mediaId: Long,
    val recognizedText: String,
    val documentCategory: DocumentCategory,
    val ocrStatus: Int,
    val updatedAtMillis: Long,
) {
    companion object {
        const val STATUS_PENDING = 0
        const val STATUS_HAS_TEXT = 1
        const val STATUS_EMPTY = 2
    }
}

data class PersonCluster(
    val clusterId: Long,
    val name: String?,
    val faceCount: Int,
    val coverFaceThumbPath: String?,
    val coverMediaId: Long?,
    val isHidden: Boolean,
)

data class FaceDetectionRecord(
    val id: Long,
    val mediaId: Long,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val clusterId: Long?,
    val qualityScore: Float,
    val thumbPath: String?,
)

sealed interface FaceModelState {
    data object NotInstalled : FaceModelState
    data class Downloading(val mirrorLabel: String, val progressPercent: Int) : FaceModelState
    data object Verifying : FaceModelState
    data class Ready(val fileSizeBytes: Long, val sha256Short: String) : FaceModelState
    data class Error(val message: String) : FaceModelState
}
