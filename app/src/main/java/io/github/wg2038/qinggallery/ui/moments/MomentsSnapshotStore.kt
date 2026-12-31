package io.github.wg2038.qinggallery.ui.moments

import io.github.wg2038.qinggallery.data.update.writeTextAtomically
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.MemoryStoryKind
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule
import java.io.File
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact, process-surviving projection of the last rendered Moments page.
 *
 * Only full [MediaItem] records that are actually painted (story/capsule covers, capsule previews
 * and the six rediscover tiles) are persisted; collection item lists are stored as ids so a large
 * library cannot balloon the cache file. The remaining ids are rehydrated into lightweight stubs
 * that keep collection opening and item counts working until the live curation pipeline replaces
 * the state.
 */
internal data class MomentsPersistedSnapshot(
    val todayEpochDay: Long,
    val hiddenBucketIds: Set<Long>,
    val stories: List<PersistedStory>,
    val yearCapsules: List<PersistedCapsule>,
    val rediscover: List<MediaItem>,
) {
    fun toUiState(): MomentsUiState = MomentsUiState(
        isLoading = false,
        stories = stories.map { story ->
            MemoryStory(
                id = story.id,
                kind = story.kind,
                cover = story.cover,
                items = rehydrateItems(
                    itemIds = story.itemIds,
                    fullItems = listOf(story.cover),
                ),
                cityName = story.cityName,
                startMillis = story.startMillis,
                endMillis = story.endMillis,
                years = story.years,
                dayCount = story.dayCount,
            )
        },
        rediscover = rediscover,
        yearCapsules = yearCapsules.map { capsule ->
            YearCapsule(
                year = capsule.year,
                count = capsule.count,
                cover = capsule.cover,
                startMillis = capsule.startMillis,
                endMillis = capsule.endMillis,
                items = rehydrateItems(
                    itemIds = capsule.itemIds,
                    fullItems = listOfNotNull(capsule.cover, capsule.preview),
                ),
            )
        },
    )

    internal data class PersistedStory(
        val id: String,
        val kind: MemoryStoryKind,
        val cover: MediaItem,
        val itemIds: List<Long>,
        val cityName: String?,
        val startMillis: Long,
        val endMillis: Long,
        val years: List<Int>,
        val dayCount: Int,
    )

    internal data class PersistedCapsule(
        val year: Int,
        val count: Int,
        val cover: MediaItem,
        val preview: MediaItem?,
        val itemIds: List<Long>,
        val startMillis: Long,
        val endMillis: Long,
    )

    companion object {
        private const val SCHEMA_VERSION = 1

        internal fun fromUiState(
            state: MomentsUiState,
            today: LocalDate,
            hiddenBucketIds: Set<Long>,
        ): MomentsPersistedSnapshot? {
            if (state.isLoading) return null
            val hasContent = state.stories.isNotEmpty() ||
                state.rediscover.isNotEmpty() ||
                state.yearCapsules.isNotEmpty()
            if (!hasContent) return null
            return MomentsPersistedSnapshot(
                todayEpochDay = today.toEpochDay(),
                hiddenBucketIds = hiddenBucketIds.toSet(),
                stories = state.stories.map { story ->
                    PersistedStory(
                        id = story.id,
                        kind = story.kind,
                        cover = story.cover,
                        itemIds = story.items.map { it.id },
                        cityName = story.cityName,
                        startMillis = story.startMillis,
                        endMillis = story.endMillis,
                        years = story.years,
                        dayCount = story.dayCount,
                    )
                },
                yearCapsules = state.yearCapsules.map { capsule ->
                    PersistedCapsule(
                        year = capsule.year,
                        count = capsule.count,
                        cover = capsule.cover,
                        preview = capsule.items.firstOrNull { it.id != capsule.cover.id },
                        itemIds = capsule.items.map { it.id },
                        startMillis = capsule.startMillis,
                        endMillis = capsule.endMillis,
                    )
                },
                rediscover = state.rediscover,
            )
        }

        internal fun fromJson(raw: String): MomentsPersistedSnapshot? = runCatching {
            val json = JSONObject(raw)
            if (json.optInt("schemaVersion") != SCHEMA_VERSION) return null
            val hiddenArray = json.optJSONArray("hiddenBucketIds") ?: JSONArray()
            val hidden = HashSet<Long>(hiddenArray.length())
            for (i in 0 until hiddenArray.length()) {
                hidden += hiddenArray.optLong(i)
            }
            val storyArray = json.optJSONArray("stories") ?: JSONArray()
            val stories = ArrayList<PersistedStory>(storyArray.length())
            for (i in 0 until storyArray.length()) {
                storyArray.optJSONObject(i)?.let(::parseStory)?.let(stories::add)
            }
            val capsuleArray = json.optJSONArray("yearCapsules") ?: JSONArray()
            val capsules = ArrayList<PersistedCapsule>(capsuleArray.length())
            for (i in 0 until capsuleArray.length()) {
                capsuleArray.optJSONObject(i)?.let(::parseCapsule)?.let(capsules::add)
            }
            val rediscoverArray = json.optJSONArray("rediscover") ?: JSONArray()
            val rediscover = ArrayList<MediaItem>(rediscoverArray.length())
            for (i in 0 until rediscoverArray.length()) {
                rediscoverArray.optJSONObject(i)?.let(::parseMediaItem)?.let(rediscover::add)
            }
            MomentsPersistedSnapshot(
                todayEpochDay = json.optLong("todayEpochDay"),
                hiddenBucketIds = hidden,
                stories = stories,
                yearCapsules = capsules,
                rediscover = rediscover,
            )
        }.getOrNull()

        internal fun toJson(snapshot: MomentsPersistedSnapshot): String = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("todayEpochDay", snapshot.todayEpochDay)
            put("hiddenBucketIds", JSONArray().apply {
                snapshot.hiddenBucketIds.forEach { put(it) }
            })
            put("stories", JSONArray().apply {
                snapshot.stories.forEach { put(storyToJson(it)) }
            })
            put("yearCapsules", JSONArray().apply {
                snapshot.yearCapsules.forEach { put(capsuleToJson(it)) }
            })
            put("rediscover", JSONArray().apply {
                snapshot.rediscover.forEach { put(mediaItemToJson(it)) }
            })
        }.toString()

        private fun storyToJson(story: PersistedStory): JSONObject = JSONObject().apply {
            put("id", story.id)
            put("kind", story.kind.name)
            put("cover", mediaItemToJson(story.cover))
            put("itemIds", JSONArray().apply { story.itemIds.forEach { put(it) } })
            putNullableString("cityName", story.cityName)
            put("startMillis", story.startMillis)
            put("endMillis", story.endMillis)
            put("years", JSONArray().apply { story.years.forEach { put(it) } })
            put("dayCount", story.dayCount)
        }

        private fun parseStory(json: JSONObject): PersistedStory? {
            val id = json.optString("id")
            val kind = MemoryStoryKind.entries.firstOrNull { it.name == json.optString("kind") }
                ?: return null
            val cover = json.optJSONObject("cover")?.let(::parseMediaItem) ?: return null
            val idsArray = json.optJSONArray("itemIds") ?: JSONArray()
            val itemIds = ArrayList<Long>(idsArray.length())
            for (i in 0 until idsArray.length()) {
                itemIds += idsArray.optLong(i)
            }
            val yearsArray = json.optJSONArray("years") ?: JSONArray()
            val years = ArrayList<Int>(yearsArray.length())
            for (i in 0 until yearsArray.length()) {
                years += yearsArray.optInt(i)
            }
            return PersistedStory(
                id = id,
                kind = kind,
                cover = cover,
                itemIds = itemIds,
                cityName = json.optNullableString("cityName"),
                startMillis = json.optLong("startMillis"),
                endMillis = json.optLong("endMillis"),
                years = years,
                dayCount = json.optInt("dayCount"),
            )
        }

        private fun capsuleToJson(capsule: PersistedCapsule): JSONObject = JSONObject().apply {
            put("year", capsule.year)
            put("count", capsule.count)
            put("cover", mediaItemToJson(capsule.cover))
            if (capsule.preview != null) {
                put("preview", mediaItemToJson(capsule.preview))
            } else {
                put("preview", JSONObject.NULL)
            }
            put("itemIds", JSONArray().apply { capsule.itemIds.forEach { put(it) } })
            put("startMillis", capsule.startMillis)
            put("endMillis", capsule.endMillis)
        }

        private fun parseCapsule(json: JSONObject): PersistedCapsule? {
            val cover = json.optJSONObject("cover")?.let(::parseMediaItem) ?: return null
            val idsArray = json.optJSONArray("itemIds") ?: JSONArray()
            val itemIds = ArrayList<Long>(idsArray.length())
            for (i in 0 until idsArray.length()) {
                itemIds += idsArray.optLong(i)
            }
            return PersistedCapsule(
                year = json.optInt("year"),
                count = json.optInt("count"),
                cover = cover,
                preview = if (json.isNull("preview")) {
                    null
                } else {
                    json.optJSONObject("preview")?.let(::parseMediaItem)
                },
                itemIds = itemIds,
                startMillis = json.optLong("startMillis"),
                endMillis = json.optLong("endMillis"),
            )
        }

        private fun mediaItemToJson(item: MediaItem): JSONObject = JSONObject().apply {
            put("id", item.id)
            put("contentUri", item.contentUri)
            put("displayName", item.displayName)
            put("mimeType", item.mimeType)
            put("mediaType", item.mediaType.name)
            put("dateTakenMillis", item.dateTakenMillis)
            put("dateAddedSeconds", item.dateAddedSeconds)
            put("dateModifiedSeconds", item.dateModifiedSeconds)
            put("generationModified", item.generationModified)
            put("sizeBytes", item.sizeBytes)
            put("width", item.width)
            put("height", item.height)
            put("durationMillis", item.durationMillis)
            put("bucketId", item.bucketId)
            put("bucketName", item.bucketName)
            put("relativePath", item.relativePath)
            put("isFavorite", item.isFavorite)
            put("isTrashed", item.isTrashed)
            putNullableDouble("latitude", item.latitude)
            putNullableDouble("longitude", item.longitude)
            putNullableString("locationLabel", item.locationLabel)
            putNullableString("locationLocale", item.locationLocale)
            putNullableLong("trashedAtMillis", item.trashedAtMillis)
            put("geocodeStatus", item.geocodeStatus)
            put("dateTakenProbed", item.dateTakenProbed)
            put("hasCameraExif", item.hasCameraExif)
        }

        private fun parseMediaItem(json: JSONObject): MediaItem? {
            val id = json.optLong("id", Long.MIN_VALUE)
            if (id == Long.MIN_VALUE) return null
            return MediaItem(
                id = id,
                contentUri = json.optString("contentUri"),
                displayName = json.optString("displayName"),
                mimeType = json.optString("mimeType"),
                mediaType = MediaType.entries.firstOrNull { it.name == json.optString("mediaType") }
                    ?: MediaType.IMAGE,
                dateTakenMillis = json.optLong("dateTakenMillis"),
                dateAddedSeconds = json.optLong("dateAddedSeconds"),
                dateModifiedSeconds = json.optLong("dateModifiedSeconds"),
                generationModified = json.optLong("generationModified"),
                sizeBytes = json.optLong("sizeBytes"),
                width = json.optInt("width"),
                height = json.optInt("height"),
                durationMillis = json.optLong("durationMillis"),
                bucketId = json.optLong("bucketId"),
                bucketName = json.optString("bucketName"),
                relativePath = json.optString("relativePath"),
                isFavorite = json.optBoolean("isFavorite"),
                isTrashed = json.optBoolean("isTrashed"),
                latitude = json.optNullableDouble("latitude"),
                longitude = json.optNullableDouble("longitude"),
                locationLabel = json.optNullableString("locationLabel"),
                locationLocale = json.optNullableString("locationLocale"),
                trashedAtMillis = json.optNullableLong("trashedAtMillis"),
                geocodeStatus = json.optInt("geocodeStatus"),
                dateTakenProbed = json.optBoolean("dateTakenProbed", true),
                hasCameraExif = json.optBoolean("hasCameraExif"),
            )
        }

        private fun rehydrateItems(
            itemIds: List<Long>,
            fullItems: List<MediaItem>,
        ): List<MediaItem> {
            val byId = fullItems.associateBy { it.id }
            return itemIds.map { id -> byId[id] ?: stubMediaItem(id) }
        }

        /** Lightweight identity placeholder for collection items whose metadata is not painted. */
        private fun stubMediaItem(id: Long): MediaItem = MediaItem(
            id = id,
            contentUri = "",
            displayName = "",
            mimeType = "",
            mediaType = MediaType.IMAGE,
            dateTakenMillis = 0L,
            dateAddedSeconds = 0L,
            dateModifiedSeconds = 0L,
            sizeBytes = 0L,
            width = 0,
            height = 0,
            durationMillis = 0L,
            bucketId = 0L,
            bucketName = "",
            relativePath = "",
            isFavorite = false,
            isTrashed = false,
            hasCameraExif = true,
        )

        private fun JSONObject.putNullableString(key: String, value: String?) {
            if (value == null) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONObject.putNullableDouble(key: String, value: Double?) {
            if (value == null) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONObject.putNullableLong(key: String, value: Long?) {
            if (value == null) put(key, JSONObject.NULL) else put(key, value)
        }

        private fun JSONObject.optNullableString(key: String): String? =
            if (!has(key) || isNull(key)) null else optString(key)

        private fun JSONObject.optNullableDouble(key: String): Double? =
            if (!has(key) || isNull(key)) null else optDouble(key)

        private fun JSONObject.optNullableLong(key: String): Long? =
            if (!has(key) || isNull(key)) null else optLong(key)
    }
}

/** Atomic on-disk cache for the last successful Moments projection. */
class MomentsSnapshotStore(private val file: File) {

    private val lock = Any()

    internal fun load(): MomentsPersistedSnapshot? = synchronized(lock) {
        runCatching {
            if (!file.exists() || file.length() <= 0L) return null
            MomentsPersistedSnapshot.fromJson(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    internal fun save(snapshot: MomentsPersistedSnapshot) {
        val encoded = runCatching { MomentsPersistedSnapshot.toJson(snapshot) }.getOrNull() ?: return
        synchronized(lock) {
            try {
                writeTextAtomically(file, encoded)
            } catch (_: Throwable) {
                // Cache persistence is best effort; the live pipeline still owns correctness.
            }
        }
    }

    internal fun delete() {
        synchronized(lock) {
            try {
                if (file.exists()) file.delete()
            } catch (_: Throwable) {
                // Best effort cleanup; a stale file is rejected by day/hidden validation.
            }
        }
    }
}
