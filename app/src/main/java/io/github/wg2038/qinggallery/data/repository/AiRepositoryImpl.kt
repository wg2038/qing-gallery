package io.github.wg2038.qinggallery.data.repository

import android.net.Uri
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.ai.FaceModelManager
import io.github.wg2038.qinggallery.data.ai.LocalFaceEngine
import io.github.wg2038.qinggallery.data.ai.LocalOcrEngine
import io.github.wg2038.qinggallery.data.local.dao.AiDao
import io.github.wg2038.qinggallery.data.local.dao.FaceCoverProjection
import io.github.wg2038.qinggallery.data.local.entity.FaceClusterEntity
import io.github.wg2038.qinggallery.data.local.entity.FaceDetectionEntity
import io.github.wg2038.qinggallery.data.local.entity.FaceMediaScanEntity
import io.github.wg2038.qinggallery.data.local.entity.MediaEntity
import io.github.wg2038.qinggallery.data.local.entity.OcrTextEntity
import io.github.wg2038.qinggallery.domain.model.DocumentCategory
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord
import io.github.wg2038.qinggallery.domain.model.PersonCluster
import io.github.wg2038.qinggallery.domain.repository.AiRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.ClusterableFace
import io.github.wg2038.qinggallery.domain.usecase.FaceAlignmentMath
import io.github.wg2038.qinggallery.domain.usecase.FaceClusteringUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class AiRepositoryImpl(
    private val aiDao: AiDao,
    private val preferencesRepository: PreferencesRepository,
    private val ocrEngine: LocalOcrEngine,
    private val faceEngine: LocalFaceEngine,
    private val modelManager: FaceModelManager,
    private val dispatchers: DispatcherProvider,
) : AiRepository {

    private val clusterMutex = Mutex()
    override val modelState: StateFlow<FaceModelState> = modelManager.state

    override fun observeOcrRecord(mediaId: Long): Flow<MediaOcrRecord?> =
        aiDao.observeOcrByMediaId(mediaId).map { it?.toDomain() }

    override fun observeAllOcrTexts(): Flow<List<MediaOcrRecord>> =
        aiDao.observeAllNonEmptyOcrTexts().map { list -> list.map(OcrTextEntity::toDomain) }

    override fun observeVisiblePeople(): Flow<List<PersonCluster>> =
        aiDao.observeAllClusters().mapLatest { clusters ->
            val visible = clusters.filter {
                !it.isHidden && (it.faceCount >= 2 || !it.label.isNullOrBlank())
            }
            if (visible.isEmpty()) return@mapLatest emptyList()
            val covers = aiDao.getAllFaceCovers()
            val facesById = covers.associateBy { it.id }
            val firstByCluster = HashMap<Long, FaceCoverProjection>()
            for (face in covers) {
                val cid = face.clusterId ?: continue
                if (!firstByCluster.containsKey(cid)) {
                    firstByCluster[cid] = face
                }
            }
            visible.map { c ->
                val coverFace = c.coverFaceId?.let { facesById[it] }
                    ?: firstByCluster[c.clusterId]
                PersonCluster(
                    clusterId = c.clusterId,
                    name = c.label,
                    faceCount = c.faceCount,
                    coverFaceThumbPath = coverFace?.thumbPath,
                    coverMediaId = coverFace?.mediaId,
                    isHidden = c.isHidden,
                )
            }
        }

    override fun observePersonMedia(clusterId: Long): Flow<List<MediaItem>> =
        aiDao.observeMediaForPerson(clusterId).map { list -> list.map(MediaEntity::toDomain) }

    override fun observePersonCluster(clusterId: Long): Flow<PersonCluster?> =
        aiDao.observeAllClusters().mapLatest { clusters ->
            val target = clusters.firstOrNull { it.clusterId == clusterId } ?: return@mapLatest null
            val faces = aiDao.getFaceCoversForCluster(clusterId, target.coverFaceId)
            val cover = target.coverFaceId?.let { id -> faces.firstOrNull { it.id == id } }
                ?: faces.firstOrNull { it.clusterId == clusterId }
            PersonCluster(
                clusterId = target.clusterId,
                name = target.label,
                faceCount = target.faceCount,
                coverFaceThumbPath = cover?.thumbPath,
                coverMediaId = cover?.mediaId,
                isHidden = target.isHidden,
            )
        }

    override fun observeIndexedOcrCount(): Flow<Int> = aiDao.observeIndexedOcrCount()

    override fun observeDetectedFaceMediaCount(): Flow<Int> = aiDao.observeDetectedFaceMediaCount()

    override suspend fun searchOcrMediaIds(query: String): List<Long> = withContext(dispatchers.io) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val escaped = clean
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        aiDao.searchOcrMediaIds(escaped)
    }

    override suspend fun searchPeopleMediaIds(query: String): List<Long> = withContext(dispatchers.io) {
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) return@withContext emptyList()
        val clusters = aiDao.getAllClustersSnapshot()
        val matchingIds = clusters.filter { cluster ->
            val lbl = cluster.label?.trim()?.lowercase() ?: return@filter false
            !cluster.isHidden && lbl.contains(clean)
        }.map { it.clusterId }
        if (matchingIds.isEmpty()) return@withContext emptyList()
        matchingIds.chunked(400)
            .flatMap { chunk -> aiDao.getFaceCoversByClusterIds(chunk) }
            .map { it.mediaId }
            .distinct()
    }

    override suspend fun indexSingleMediaOcr(item: MediaItem): MediaOcrRecord? = withContext(dispatchers.io) {
        val res = ocrEngine.recognize(item) ?: return@withContext null
        val status = if (res.recognizedText.isNotBlank()) {
            MediaOcrRecord.STATUS_HAS_TEXT
        } else {
            MediaOcrRecord.STATUS_EMPTY
        }
        val entity = OcrTextEntity(
            mediaId = item.id,
            recognizedText = res.recognizedText,
            documentCategory = res.category.name,
            ocrStatus = status,
            updatedAtMillis = System.currentTimeMillis(),
        )
        aiDao.upsertOcrText(entity)
        entity.toDomain()
    }

    override suspend fun runIncrementalOcrBatch(limit: Int): Int = withContext(dispatchers.io) {
        val hiddenIds = preferencesRepository.hiddenBucketIds.first().toList()
        val batch = aiDao.getImagesNeedingOcr(
            limit = limit,
            hasHidden = if (hiddenIds.isEmpty()) 0 else 1,
            hiddenBucketIds = hiddenIds.ifEmpty { listOf(-1L) },
        )
        var processed = 0
        for (entity in batch) {
            val res = ocrEngine.recognize(entity.toDomain())
            val ocrEntity = if (res != null && res.recognizedText.isNotBlank()) {
                OcrTextEntity(
                    mediaId = entity.id,
                    recognizedText = res.recognizedText,
                    documentCategory = res.category.name,
                    ocrStatus = MediaOcrRecord.STATUS_HAS_TEXT,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            } else {
                OcrTextEntity(
                    mediaId = entity.id,
                    recognizedText = "",
                    documentCategory = DocumentCategory.NONE.name,
                    ocrStatus = MediaOcrRecord.STATUS_EMPTY,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            }
            aiDao.upsertOcrText(ocrEntity)
            processed++
        }
        processed
    }

    override suspend fun runIncrementalFaceBatch(limit: Int): Int = withContext(dispatchers.io) {
        val hiddenIds = preferencesRepository.hiddenBucketIds.first().toList()
        val modelReady = modelManager.isModelReady
        val batch = aiDao.getImagesNeedingFaceScan(
            limit = limit,
            modelReady = if (modelReady) 1 else 0,
            hasHidden = if (hiddenIds.isEmpty()) 0 else 1,
            hiddenBucketIds = hiddenIds.ifEmpty { listOf(-1L) },
        )
        var embeddedAny = false
        for (entity in batch) {
            val item = entity.toDomain()
            val existingFaces = aiDao.getFacesForMedia(entity.id)
            if (existingFaces.isNotEmpty() && modelReady) {
                var allEmbedded = true
                val updated = existingFaces.map { f ->
                    if (f.embeddingBlob != null) {
                        f
                    } else {
                        val emb = faceEngine.computeEmbeddingFromLandmarks(item, f.landmarksPacked)
                        if (emb != null) embeddedAny = true else allEmbedded = false
                        f.copy(embeddingBlob = emb)
                    }
                }
                aiDao.insertFaceDetections(updated)
                aiDao.upsertFaceMediaScan(
                    FaceMediaScanEntity(
                        mediaId = entity.id,
                        scanStatus = if (allEmbedded) FaceMediaScanEntity.STATUS_COMPLETE else FaceMediaScanEntity.STATUS_NEEDS_EMBED,
                        faceCount = updated.size,
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
            } else {
                val detected = faceEngine.detectAndEmbed(item)
                existingFaces.forEach { faceEngine.deleteThumbFile(it.thumbPath) }
                aiDao.deleteFacesForMedia(entity.id)
                if (detected.isEmpty()) {
                    aiDao.upsertFaceMediaScan(
                        FaceMediaScanEntity(
                            mediaId = entity.id,
                            scanStatus = FaceMediaScanEntity.STATUS_NO_FACE,
                            faceCount = 0,
                            updatedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                } else {
                    val entities = detected.map { d ->
                        FaceDetectionEntity(
                            mediaId = entity.id,
                            leftNorm = d.leftNorm,
                            topNorm = d.topNorm,
                            rightNorm = d.rightNorm,
                            bottomNorm = d.bottomNorm,
                            landmarksPacked = d.landmarksPacked,
                            embeddingBlob = d.embeddingBlob,
                            clusterId = null,
                            qualityScore = d.qualityScore,
                            thumbPath = d.thumbPath,
                        )
                    }
                    aiDao.insertFaceDetections(entities)
                    if (entities.any { it.embeddingBlob != null }) embeddedAny = true
                    val hasAll = entities.all { it.embeddingBlob != null }
                    aiDao.upsertFaceMediaScan(
                        FaceMediaScanEntity(
                            mediaId = entity.id,
                            scanStatus = if (hasAll) FaceMediaScanEntity.STATUS_COMPLETE else FaceMediaScanEntity.STATUS_NEEDS_EMBED,
                            faceCount = entities.size,
                            updatedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }
        if (embeddedAny) {
            reclusterAllFaces()
        }
        batch.size
    }

    override suspend fun reclusterAllFaces() = withContext(dispatchers.io) {
        clusterMutex.withLock {
            val allClusters = aiDao.getAllClustersSnapshot()
            val lockedIds = allClusters.filter { it.isManualLocked }.map { it.clusterId }.toSet()
            val unlockedToDelete = allClusters.filter { !it.isManualLocked }.map { it.clusterId }
            val embeddedFaces = aiDao.getEmbeddedFaceDetections()
            if (embeddedFaces.isEmpty()) {
                if (unlockedToDelete.isNotEmpty()) {
                    aiDao.applyReclusterResult(
                        clusterIdsToDelete = unlockedToDelete,
                        clustersToUpdate = emptyList(),
                        lockedAssignments = emptyMap(),
                        newClusters = emptyList(),
                    )
                }
                return@withLock
            }

            val clusterables = embeddedFaces.mapNotNull { f ->
                val vec = f.embeddingBlob?.let { FaceAlignmentMath.unpackFloatEmbedding(it) } ?: return@mapNotNull null
                if (vec.isEmpty()) return@mapNotNull null
                val locked = f.clusterId?.takeIf { it in lockedIds }
                ClusterableFace(
                    faceId = f.id,
                    embedding = vec,
                    qualityScore = f.qualityScore,
                    lockedClusterId = locked,
                )
            }

            val proposed = FaceClusteringUseCase.clusterFaces(clusterables)
            val now = System.currentTimeMillis()
            val lockedById = allClusters.associateBy { it.clusterId }
            val clustersToUpdate = ArrayList<FaceClusterEntity>()
            val lockedAssignments = LinkedHashMap<Long, List<Long>>()
            val newClusters = ArrayList<Pair<FaceClusterEntity, List<Long>>>()

            for (group in proposed) {
                val existing = group.existingLockedClusterId?.let { lockedById[it] }
                if (existing != null) {
                    clustersToUpdate.add(
                        existing.copy(
                            coverFaceId = group.bestCoverFaceId,
                            faceCount = group.memberFaceIds.size,
                            updatedAtMillis = now,
                        ),
                    )
                    lockedAssignments[existing.clusterId] = group.memberFaceIds
                } else {
                    newClusters.add(
                        FaceClusterEntity(
                            label = null,
                            coverFaceId = group.bestCoverFaceId,
                            faceCount = group.memberFaceIds.size,
                            isManualLocked = false,
                            isHidden = false,
                            updatedAtMillis = now,
                        ) to group.memberFaceIds,
                    )
                }
            }

            aiDao.applyReclusterResult(
                clusterIdsToDelete = unlockedToDelete,
                clustersToUpdate = clustersToUpdate,
                lockedAssignments = lockedAssignments,
                newClusters = newClusters,
            )
        }
    }

    override suspend fun renamePerson(clusterId: Long, name: String) = withContext(dispatchers.io) {
        aiDao.renameCluster(clusterId, name.trim().ifEmpty { null }, System.currentTimeMillis())
    }

    override suspend fun mergePersons(sourceClusterIds: List<Long>, targetClusterId: Long) = withContext(dispatchers.io) {
        val sources = sourceClusterIds.filter { it != targetClusterId }.distinct()
        if (sources.isEmpty()) return@withContext
        clusterMutex.withLock {
            aiDao.mergeClusters(
                sourceClusterIds = sources,
                targetClusterId = targetClusterId,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    override suspend fun setPersonHidden(clusterId: Long, hidden: Boolean) = withContext(dispatchers.io) {
        aiDao.setClusterHidden(clusterId, hidden, System.currentTimeMillis())
    }

    override suspend fun downloadFaceModel(): Boolean {
        val ok = modelManager.downloadFromMirrors()
        if (ok) runIncrementalFaceBatch(limit = 30)
        return ok
    }

    override fun cancelFaceModelDownload() = modelManager.cancelDownload()

    override suspend fun importFaceModel(uri: Uri): Boolean {
        val ok = modelManager.importLocalModel(uri)
        if (ok) runIncrementalFaceBatch(limit = 30)
        return ok
    }

    override suspend fun deleteFaceModel() = modelManager.deleteModel()

    override suspend fun purgeMediaIds(mediaIds: List<Long>) = withContext(dispatchers.io) {
        if (mediaIds.isEmpty()) return@withContext
        val doomedFaces = mediaIds.chunked(400).flatMap { chunk ->
            aiDao.getFaceCoversByMediaIds(chunk)
        }
        doomedFaces.forEach { faceEngine.deleteThumbFile(it.thumbPath) }
        aiDao.purgeMediaIds(mediaIds)
        reclusterAllFaces()
    }

    override suspend fun resetAllAiIndexes() = withContext(dispatchers.io) {
        aiDao.clearAllOcrTexts()
        aiDao.clearAllClusters()
        val faces = aiDao.getAllFaceCovers()
        faces.forEach { faceEngine.deleteThumbFile(it.thumbPath) }
        aiDao.clearAllFaceDetections()
        aiDao.clearAllFaceScans()
    }
}
