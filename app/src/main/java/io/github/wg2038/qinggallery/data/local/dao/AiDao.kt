package io.github.wg2038.qinggallery.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import io.github.wg2038.qinggallery.data.local.entity.FaceClusterEntity
import io.github.wg2038.qinggallery.data.local.entity.FaceDetectionEntity
import io.github.wg2038.qinggallery.data.local.entity.FaceMediaScanEntity
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.local.entity.OcrTextEntity
import kotlinx.coroutines.flow.Flow

data class FaceCoverProjection(
    val id: Long,
    val mediaId: Long,
    val clusterId: Long?,
    val qualityScore: Float,
    val thumbPath: String?,
)

@Dao
interface AiDao {

    @Query("SELECT * FROM ocr_texts WHERE mediaId = :mediaId LIMIT 1")
    fun observeOcrByMediaId(mediaId: Long): Flow<OcrTextEntity?>

    @Query("SELECT * FROM ocr_texts WHERE ocrStatus = 1")
    fun observeAllNonEmptyOcrTexts(): Flow<List<OcrTextEntity>>

    @Query("SELECT * FROM ocr_texts WHERE documentCategory = :category AND ocrStatus = 1")
    fun observeOcrByCategory(category: String): Flow<List<OcrTextEntity>>

    @Query(
        """
        SELECT mediaId FROM ocr_texts
        WHERE ocrStatus = 1 AND LOWER(recognizedText) LIKE '%' || LOWER(:escapedTerm) || '%' ESCAPE '\'
        """,
    )
    suspend fun searchOcrMediaIds(escapedTerm: String): List<Long>

    @Query(
        """
        SELECT m.* FROM media_items AS m
        LEFT JOIN ocr_texts AS o ON m.id = o.mediaId
        WHERE m.isTrashed = 0
          AND m.mediaType = 'IMAGE'
          AND o.mediaId IS NULL
          AND (:hasHidden = 0 OR m.bucketId NOT IN (:hiddenBucketIds))
        ORDER BY m.effectiveDateMillis DESC
        LIMIT :limit
        """,
    )
    suspend fun getImagesNeedingOcr(
        limit: Int,
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): List<MediaEntity>

    @Upsert
    suspend fun upsertOcrText(entity: OcrTextEntity)

    @Query("DELETE FROM ocr_texts WHERE mediaId IN (:mediaIds)")
    suspend fun deleteOcrByMediaIds(mediaIds: List<Long>)

    @Query("DELETE FROM ocr_texts")
    suspend fun clearAllOcrTexts()

    @Query(
        """
        SELECT m.* FROM media_items AS m
        LEFT JOIN face_media_scan AS f ON m.id = f.mediaId
        WHERE m.isTrashed = 0
          AND m.mediaType = 'IMAGE'
          AND (f.mediaId IS NULL OR f.scanStatus = 0 OR (:modelReady = 1 AND f.scanStatus = 1))
          AND (:hasHidden = 0 OR m.bucketId NOT IN (:hiddenBucketIds))
        ORDER BY m.effectiveDateMillis DESC
        LIMIT :limit
        """,
    )
    suspend fun getImagesNeedingFaceScan(
        limit: Int,
        modelReady: Int,
        hasHidden: Int,
        hiddenBucketIds: List<Long>,
    ): List<MediaEntity>

    @Upsert
    suspend fun upsertFaceMediaScan(scan: FaceMediaScanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFaceDetections(faces: List<FaceDetectionEntity>): List<Long>

    @Query("SELECT * FROM face_detections WHERE mediaId = :mediaId")
    suspend fun getFacesForMedia(mediaId: Long): List<FaceDetectionEntity>

    @Query("SELECT * FROM face_detections")
    suspend fun getAllFaceDetections(): List<FaceDetectionEntity>

    @Query("SELECT * FROM face_detections WHERE embeddingBlob IS NOT NULL")
    suspend fun getEmbeddedFaceDetections(): List<FaceDetectionEntity>

    @Query("SELECT id, mediaId, clusterId, qualityScore, thumbPath FROM face_detections")
    suspend fun getAllFaceCovers(): List<FaceCoverProjection>

    @Query(
        """
        SELECT id, mediaId, clusterId, qualityScore, thumbPath
        FROM face_detections
        WHERE clusterId = :clusterId OR id = :coverFaceId
        """,
    )
    suspend fun getFaceCoversForCluster(clusterId: Long, coverFaceId: Long?): List<FaceCoverProjection>

    @Query("SELECT id, mediaId, clusterId, qualityScore, thumbPath FROM face_detections WHERE clusterId IN (:clusterIds)")
    suspend fun getFaceCoversByClusterIds(clusterIds: List<Long>): List<FaceCoverProjection>

    @Query("SELECT id, mediaId, clusterId, qualityScore, thumbPath FROM face_detections WHERE mediaId IN (:mediaIds)")
    suspend fun getFaceCoversByMediaIds(mediaIds: List<Long>): List<FaceCoverProjection>

    @Query("DELETE FROM face_detections WHERE mediaId = :mediaId")
    suspend fun deleteFacesForMedia(mediaId: Long)

    @Query("DELETE FROM face_detections WHERE mediaId IN (:mediaIds)")
    suspend fun deleteFacesByMediaIds(mediaIds: List<Long>)

    @Query("DELETE FROM face_media_scan WHERE mediaId IN (:mediaIds)")
    suspend fun deleteFaceScanByMediaIds(mediaIds: List<Long>)

    @Query("UPDATE face_detections SET clusterId = :clusterId WHERE id = :faceId")
    suspend fun assignFaceCluster(faceId: Long, clusterId: Long?)

    @Query("UPDATE face_detections SET clusterId = :clusterId WHERE id IN (:faceIds)")
    suspend fun assignFacesToCluster(clusterId: Long, faceIds: List<Long>)

    @Query("SELECT * FROM face_clusters ORDER BY (label IS NULL) ASC, faceCount DESC, updatedAtMillis DESC")
    fun observeAllClusters(): Flow<List<FaceClusterEntity>>

    @Query("SELECT * FROM face_clusters WHERE clusterId = :clusterId LIMIT 1")
    suspend fun getClusterById(clusterId: Long): FaceClusterEntity?

    @Query("SELECT * FROM face_clusters")
    suspend fun getAllClustersSnapshot(): List<FaceClusterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCluster(cluster: FaceClusterEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClusters(clusters: List<FaceClusterEntity>): List<Long>

    @Upsert
    suspend fun upsertClusters(clusters: List<FaceClusterEntity>)

    @Query("UPDATE face_clusters SET label = :label, isManualLocked = 1, updatedAtMillis = :updatedAt WHERE clusterId = :clusterId")
    suspend fun renameCluster(clusterId: Long, label: String?, updatedAt: Long)

    @Query("UPDATE face_clusters SET isHidden = :hidden, updatedAtMillis = :updatedAt WHERE clusterId = :clusterId")
    suspend fun setClusterHidden(clusterId: Long, hidden: Boolean, updatedAt: Long)

    @Query("UPDATE face_detections SET clusterId = :targetClusterId WHERE clusterId IN (:sourceClusterIds)")
    suspend fun reassignClusterFaces(sourceClusterIds: List<Long>, targetClusterId: Long)

    @Query("DELETE FROM face_clusters WHERE clusterId IN (:clusterIds)")
    suspend fun deleteClustersByIds(clusterIds: List<Long>)

    @Query("DELETE FROM face_clusters")
    suspend fun clearAllClusters()

    @Query("DELETE FROM face_detections")
    suspend fun clearAllFaceDetections()

    @Query("DELETE FROM face_media_scan")
    suspend fun clearAllFaceScans()

    @Query(
        """
        SELECT DISTINCT m.* FROM media_items AS m
        INNER JOIN face_detections AS fd ON m.id = fd.mediaId
        WHERE m.isTrashed = 0 AND fd.clusterId = :clusterId
        ORDER BY m.effectiveDateMillis DESC
        """,
    )
    fun observeMediaForPerson(clusterId: Long): Flow<List<MediaEntity>>

    @Query("SELECT COUNT(*) FROM ocr_texts WHERE ocrStatus = 1")
    fun observeIndexedOcrCount(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT mediaId) FROM face_media_scan WHERE scanStatus IN (1, 2)")
    fun observeDetectedFaceMediaCount(): Flow<Int>

    @Transaction
    suspend fun applyReclusterResult(
        clusterIdsToDelete: List<Long>,
        clustersToUpdate: List<FaceClusterEntity>,
        lockedAssignments: Map<Long, List<Long>>,
        newClusters: List<Pair<FaceClusterEntity, List<Long>>>,
    ) {
        clusterIdsToDelete.chunked(400).forEach { chunk ->
            deleteClustersByIds(chunk)
        }
        if (clustersToUpdate.isNotEmpty()) {
            upsertClusters(clustersToUpdate)
        }
        lockedAssignments.forEach { (clusterId, faceIds) ->
            faceIds.chunked(400).forEach { chunk ->
                assignFacesToCluster(clusterId, chunk)
            }
        }
        if (newClusters.isNotEmpty()) {
            val insertedIds = insertClusters(newClusters.map { it.first })
            insertedIds.forEachIndexed { index, newClusterId ->
                newClusters[index].second.chunked(400).forEach { chunk ->
                    assignFacesToCluster(newClusterId, chunk)
                }
            }
        }
    }

    @Transaction
    suspend fun mergeClusters(
        sourceClusterIds: List<Long>,
        targetClusterId: Long,
        updatedAt: Long,
    ) {
        sourceClusterIds.chunked(400).forEach { chunk ->
            reassignClusterFaces(chunk, targetClusterId)
            deleteClustersByIds(chunk)
        }
        val targetFaces = getFaceCoversForCluster(targetClusterId, null)
        val existing = getClusterById(targetClusterId) ?: return
        val bestFace = targetFaces.maxByOrNull { it.qualityScore }
        upsertClusters(
            listOf(
                existing.copy(
                    coverFaceId = bestFace?.id ?: existing.coverFaceId,
                    faceCount = targetFaces.size,
                    isManualLocked = true,
                    updatedAtMillis = updatedAt,
                ),
            ),
        )
    }

    @Transaction
    suspend fun purgeMediaIds(mediaIds: List<Long>) {
        if (mediaIds.isEmpty()) return
        mediaIds.chunked(400).forEach { chunk ->
            deleteOcrByMediaIds(chunk)
            deleteFacesByMediaIds(chunk)
            deleteFaceScanByMediaIds(chunk)
        }
    }
}
