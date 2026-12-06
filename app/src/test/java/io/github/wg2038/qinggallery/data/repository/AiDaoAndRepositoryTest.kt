package io.github.wg2038.qinggallery.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.data.ai.FaceModelManager
import io.github.wg2038.qinggallery.data.ai.LocalFaceEngine
import io.github.wg2038.qinggallery.data.ai.LocalOcrEngine
import io.github.wg2038.qinggallery.data.local.QingDatabase
import io.github.wg2038.qinggallery.data.local.entity.FaceClusterEntity
import io.github.wg2038.qinggallery.data.local.entity.FaceDetectionEntity
import io.github.wg2038.qinggallery.domain.usecase.FaceAlignmentMath
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AiDaoAndRepositoryTest {

    private lateinit var db: QingDatabase
    private lateinit var repo: AiRepositoryImpl
    private lateinit var context: Application

    private fun testDispatchers(): DispatcherProvider {
        val d = UnconfinedTestDispatcher()
        return object : DispatcherProvider {
            override val io: CoroutineDispatcher = d
            override val default: CoroutineDispatcher = d
            override val main: CoroutineDispatcher = d
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, QingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val modelManager = FaceModelManager(context)
        repo = AiRepositoryImpl(
            aiDao = db.aiDao(),
            preferencesRepository = PreferencesRepositoryImpl(context),
            ocrEngine = LocalOcrEngine(context),
            faceEngine = LocalFaceEngine(context, modelManager),
            modelManager = modelManager,
            dispatchers = testDispatchers(),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `reclusterAllFaces batches over 400 faces in single transaction while preserving locked clusters`() = runTest {
        val aiDao = db.aiDao()
        val lockedClusterId = aiDao.insertCluster(
            FaceClusterEntity(
                label = "Alice",
                coverFaceId = null,
                faceCount = 1,
                isManualLocked = true,
                isHidden = false,
                updatedAtMillis = 100L,
            ),
        )
        val staleUnlockedId = aiDao.insertCluster(
            FaceClusterEntity(
                label = null,
                coverFaceId = null,
                faceCount = 1,
                isManualLocked = false,
                isHidden = false,
                updatedAtMillis = 100L,
            ),
        )

        // Two orthogonal 4-dim unit embeddings
        val embA = FaceAlignmentMath.packFloatEmbedding(floatArrayOf(1f, 0f, 0f, 0f))
        val embB = FaceAlignmentMath.packFloatEmbedding(floatArrayOf(0f, 1f, 0f, 0f))

        // Insert 420 faces for cluster B (>400 batch boundary) and 5 faces for locked cluster A
        val detections = buildList {
            for (i in 1..5) {
                add(
                    FaceDetectionEntity(
                        mediaId = i.toLong(),
                        leftNorm = 0.1f,
                        topNorm = 0.1f,
                        rightNorm = 0.5f,
                        bottomNorm = 0.5f,
                        landmarksPacked = "",
                        embeddingBlob = embA,
                        clusterId = lockedClusterId,
                        qualityScore = i.toFloat(),
                        thumbPath = "/tmp/alice_$i.jpg",
                    ),
                )
            }
            for (i in 100..519) {
                add(
                    FaceDetectionEntity(
                        mediaId = i.toLong(),
                        leftNorm = 0.2f,
                        topNorm = 0.2f,
                        rightNorm = 0.6f,
                        bottomNorm = 0.6f,
                        landmarksPacked = "",
                        embeddingBlob = embB,
                        clusterId = staleUnlockedId,
                        qualityScore = (i % 50).toFloat(),
                        thumbPath = "/tmp/bob_$i.jpg",
                    ),
                )
            }
        }
        aiDao.insertFaceDetections(detections)

        repo.reclusterAllFaces()

        val clusters = aiDao.getAllClustersSnapshot()
        assertFalse(clusters.any { it.clusterId == staleUnlockedId })
        assertEquals(2, clusters.size)

        val lockedUpdated = clusters.first { it.clusterId == lockedClusterId }
        assertEquals("Alice", lockedUpdated.label)
        assertEquals(5, lockedUpdated.faceCount)

        val autoCluster = clusters.first { it.clusterId != lockedClusterId }
        assertEquals(420, autoCluster.faceCount)

        // Lightweight projections & observers return accurate covers & counts
        val visible = repo.observeVisiblePeople().first()
        assertEquals(2, visible.size)
        val alice = repo.observePersonCluster(lockedClusterId).first()
        assertNotNull(alice)
        assertEquals("Alice", alice?.name)
        assertEquals(5, alice?.faceCount)

        // Search by person name returns only Alice's media IDs
        val searchHits = repo.searchPeopleMediaIds("ali")
        assertEquals((1L..5L).toList(), searchHits.sorted())
    }

    @Test
    fun `purgeMediaIds deletes thumb files, cleans detections, and reclusters`() = runTest {
        val aiDao = db.aiDao()
        val thumbFile = File.createTempFile("face_thumb_", ".jpg", context.cacheDir).apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val emb = FaceAlignmentMath.packFloatEmbedding(floatArrayOf(1f, 0f, 0f, 0f))
        aiDao.insertFaceDetections(
            listOf(
                FaceDetectionEntity(
                    mediaId = 501L,
                    leftNorm = 0.1f,
                    topNorm = 0.1f,
                    rightNorm = 0.4f,
                    bottomNorm = 0.4f,
                    landmarksPacked = "",
                    embeddingBlob = emb,
                    clusterId = null,
                    qualityScore = 90f,
                    thumbPath = thumbFile.absolutePath,
                ),
            ),
        )
        repo.reclusterAllFaces()
        assertEquals(1, aiDao.getAllClustersSnapshot().size)

        repo.purgeMediaIds(listOf(501L))

        assertFalse(thumbFile.exists())
        assertTrue(aiDao.getAllFaceCovers().isEmpty())
        assertTrue(aiDao.getAllClustersSnapshot().isEmpty())
    }
}
