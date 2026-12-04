package io.github.wg2038.qinggallery.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.FaceDetectionRecord
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord

@Entity(
    tableName = "ocr_texts",
    indices = [
        Index(value = ["documentCategory"]),
        Index(value = ["ocrStatus"]),
    ],
)
data class OcrTextEntity(
    @PrimaryKey
    val mediaId: Long,
    val recognizedText: String,
    val documentCategory: String,
    val ocrStatus: Int,
    val updatedAtMillis: Long,
) {
    fun toDomain(): MediaOcrRecord = MediaOcrRecord(
        mediaId = mediaId,
        recognizedText = recognizedText,
        documentCategory = DocumentCategory.fromStorage(documentCategory),
        ocrStatus = ocrStatus,
        updatedAtMillis = updatedAtMillis,
    )
}

@Entity(
    tableName = "face_detections",
    indices = [
        Index(value = ["mediaId"]),
        Index(value = ["clusterId"]),
    ],
)
data class FaceDetectionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val mediaId: Long,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float,
    val landmarksPacked: String,
    val embeddingBlob: ByteArray?,
    val clusterId: Long?,
    val qualityScore: Float,
    val thumbPath: String?,
) {
    fun toDomain(): FaceDetectionRecord = FaceDetectionRecord(
        id = id,
        mediaId = mediaId,
        leftNorm = leftNorm,
        topNorm = topNorm,
        rightNorm = rightNorm,
        bottomNorm = bottomNorm,
        clusterId = clusterId,
        qualityScore = qualityScore,
        thumbPath = thumbPath,
    )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceDetectionEntity) return false
        return id == other.id &&
            mediaId == other.mediaId &&
            leftNorm == other.leftNorm &&
            topNorm == other.topNorm &&
            rightNorm == other.rightNorm &&
            bottomNorm == other.bottomNorm &&
            landmarksPacked == other.landmarksPacked &&
            embeddingBlob.contentEquals(other.embeddingBlob) &&
            clusterId == other.clusterId &&
            qualityScore == other.qualityScore &&
            thumbPath == other.thumbPath
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + mediaId.hashCode()
        result = 31 * result + (embeddingBlob?.contentHashCode() ?: 0)
        result = 31 * result + (clusterId?.hashCode() ?: 0)
        return result
    }
}

@Entity(tableName = "face_clusters")
data class FaceClusterEntity(
    @PrimaryKey(autoGenerate = true)
    val clusterId: Long = 0L,
    val label: String?,
    val coverFaceId: Long?,
    val faceCount: Int,
    val isManualLocked: Boolean,
    val isHidden: Boolean,
    val updatedAtMillis: Long,
)

@Entity(tableName = "face_media_scan")
data class FaceMediaScanEntity(
    @PrimaryKey
    val mediaId: Long,
    val scanStatus: Int,
    val faceCount: Int,
    val updatedAtMillis: Long,
) {
    companion object {
        const val STATUS_NEEDS_DETECT = 0
        const val STATUS_NEEDS_EMBED = 1
        const val STATUS_COMPLETE = 2
        const val STATUS_NO_FACE = 3
    }
}
