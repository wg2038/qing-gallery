package io.github.wg2038.qinggallery.domain.repository

import android.net.Uri
import io.github.wg2038.qinggallery.domain.model.FaceModelState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaOcrRecord
import io.github.wg2038.qinggallery.domain.model.PersonCluster
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface AiRepository {
    val modelState: StateFlow<FaceModelState>

    fun observeOcrRecord(mediaId: Long): Flow<MediaOcrRecord?>
    fun observeAllOcrTexts(): Flow<List<MediaOcrRecord>>
    fun observeVisiblePeople(): Flow<List<PersonCluster>>
    fun observePersonMedia(clusterId: Long): Flow<List<MediaItem>>
    fun observePersonCluster(clusterId: Long): Flow<PersonCluster?>
    fun observeIndexedOcrCount(): Flow<Int>
    fun observeDetectedFaceMediaCount(): Flow<Int>

    suspend fun searchOcrMediaIds(query: String): List<Long>
    suspend fun searchPeopleMediaIds(query: String): List<Long>

    suspend fun indexSingleMediaOcr(item: MediaItem): MediaOcrRecord?
    suspend fun runIncrementalOcrBatch(limit: Int = 25): Int
    suspend fun runIncrementalFaceBatch(limit: Int = 20): Int
    suspend fun reclusterAllFaces()

    suspend fun renamePerson(clusterId: Long, name: String)
    suspend fun mergePersons(sourceClusterIds: List<Long>, targetClusterId: Long)
    suspend fun setPersonHidden(clusterId: Long, hidden: Boolean)

    suspend fun downloadFaceModel(): Boolean
    fun cancelFaceModelDownload()
    suspend fun importFaceModel(uri: Uri): Boolean
    suspend fun deleteFaceModel()

    suspend fun purgeMediaIds(mediaIds: List<Long>)
    suspend fun resetAllAiIndexes()
}
