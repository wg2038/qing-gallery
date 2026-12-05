package io.github.wg2038.qinggallery.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.AlbumSortOrder
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.qingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qing_gallery_prefs",
)

class PreferencesRepositoryImpl(
    context: Context,
) : PreferencesRepository {

    private val dataStore = context.applicationContext.qingDataStore

    override val settings: Flow<UserGallerySettings> = dataStore.data.map { prefs ->
        val palette = prefs[KEY_PALETTE]?.let { name ->
            QingSeedPalette.entries.firstOrNull { it.name == name }
        } ?: QingSeedPalette.QingSky

        val themeMode = prefs[KEY_THEME_MODE]?.let { name ->
            QingThemeMode.entries.firstOrNull { it.name == name }
        } ?: QingThemeMode.SYSTEM

        val gridDensity = prefs[KEY_GRID_DENSITY]?.let { name ->
            GridDensityMode.entries.firstOrNull { it.name == name }
        } ?: GridDensityMode.STANDARD_3

        val sortOrder = prefs[KEY_ALBUM_SORT]?.let { name ->
            AlbumSortOrder.entries.firstOrNull { it.name == name }
        } ?: AlbumSortOrder.RECENT

        UserGallerySettings(
            themeConfig = QingThemeConfig(
                useDynamicColor = prefs[KEY_USE_DYNAMIC_COLOR] ?: true,
                palette = palette,
                themeMode = themeMode,
                amoledPureBlack = prefs[KEY_AMOLED_PURE_BLACK] ?: false,
                useSystemFont = prefs[KEY_USE_SYSTEM_FONT] ?: false,
            ),
            gridDensityMode = gridDensity,
            videoDefaultMuted = prefs[KEY_VIDEO_MUTED] ?: true,
            videoAutoPlay = prefs[KEY_VIDEO_AUTO_PLAY] ?: true,
            albumSortOrder = sortOrder,
            pinnedBucketIds = prefs[KEY_PINNED_BUCKETS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            hiddenBucketIds = prefs[KEY_HIDDEN_BUCKETS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            trashRetentionDays = prefs[KEY_TRASH_RETENTION_DAYS] ?: 30,
            stripExifOnShare = prefs[KEY_STRIP_EXIF_ON_SHARE] ?: false,
            stackSimilarPhotos = prefs[KEY_STACK_SIMILAR_PHOTOS] ?: true,
            pendingExpiredTrashCount = prefs[KEY_PENDING_EXPIRED_TRASH_COUNT] ?: 0,
            onlineMapTilesEnabled = prefs[KEY_ONLINE_MAP_TILES] ?: true,
            localAiIndexingEnabled = prefs[KEY_LOCAL_AI_ENABLED] ?: true,
            aiRequireCharging = prefs[KEY_AI_REQUIRE_CHARGING] ?: false,
            autoCheckUpdates = prefs[KEY_AUTO_CHECK_UPDATES] ?: true,
        )
    }

    override val themeConfig: Flow<QingThemeConfig> = settings.map { it.themeConfig }
    override val gridDensityMode: Flow<GridDensityMode> = settings.map { it.gridDensityMode }
    override val hiddenBucketIds: Flow<Set<Long>> = settings.map { it.hiddenBucketIds }
    override val pinnedBucketIds: Flow<Set<Long>> = settings.map { it.pinnedBucketIds }
    override val albumSortOrder: Flow<AlbumSortOrder> = settings.map { it.albumSortOrder }
    override val videoDefaultMuted: Flow<Boolean> = settings.map { it.videoDefaultMuted }
    override val videoAutoPlay: Flow<Boolean> = settings.map { it.videoAutoPlay }
    override val trashRetentionDays: Flow<Int> = settings.map { it.trashRetentionDays }
    override val stripExifOnShare: Flow<Boolean> = settings.map { it.stripExifOnShare }
    override val stackSimilarPhotos: Flow<Boolean> = settings.map { it.stackSimilarPhotos }
    override val onlineMapTilesEnabled: Flow<Boolean> = settings.map { it.onlineMapTilesEnabled }
    override val localAiIndexingEnabled: Flow<Boolean> = settings.map { it.localAiIndexingEnabled }
    override val aiRequireCharging: Flow<Boolean> = settings.map { it.aiRequireCharging }
    override val autoCheckUpdates: Flow<Boolean> = settings.map { it.autoCheckUpdates }

    override suspend fun setThemeConfig(config: QingThemeConfig) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_DYNAMIC_COLOR] = config.useDynamicColor
            prefs[KEY_PALETTE] = config.palette.name
            prefs[KEY_THEME_MODE] = config.themeMode.name
            prefs[KEY_AMOLED_PURE_BLACK] = config.amoledPureBlack
            prefs[KEY_USE_SYSTEM_FONT] = config.useSystemFont
        }
    }

    override suspend fun setGridDensityMode(mode: GridDensityMode) {
        dataStore.edit { prefs ->
            prefs[KEY_GRID_DENSITY] = mode.name
        }
    }

    override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
        updateIdSet(KEY_HIDDEN_BUCKETS, bucketId, hidden)
    }

    override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {
        updateIdSet(KEY_PINNED_BUCKETS, bucketId, pinned)
    }

    override suspend fun setAlbumSortOrder(order: AlbumSortOrder) {
        dataStore.edit { prefs ->
            prefs[KEY_ALBUM_SORT] = order.name
        }
    }

    override suspend fun setVideoDefaultMuted(muted: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_VIDEO_MUTED] = muted
        }
    }

    override suspend fun setVideoAutoPlay(autoPlay: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_VIDEO_AUTO_PLAY] = autoPlay
        }
    }

    override suspend fun setTrashRetentionDays(days: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_TRASH_RETENTION_DAYS] = days
        }
    }

    override suspend fun setStripExifOnShare(strip: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_STRIP_EXIF_ON_SHARE] = strip
        }
    }

    override suspend fun setStackSimilarPhotos(stack: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_STACK_SIMILAR_PHOTOS] = stack
        }
    }

    override suspend fun setPendingExpiredTrashCount(count: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_PENDING_EXPIRED_TRASH_COUNT] = count.coerceAtLeast(0)
        }
    }

    override suspend fun setOnlineMapTilesEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ONLINE_MAP_TILES] = enabled
        }
    }

    override suspend fun setLocalAiIndexingEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOCAL_AI_ENABLED] = enabled
        }
    }

    override suspend fun setAiRequireCharging(requireCharging: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AI_REQUIRE_CHARGING] = requireCharging
        }
    }

    override suspend fun setAutoCheckUpdates(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_UPDATES] = enabled
        }
    }

    private suspend fun updateIdSet(
        key: Preferences.Key<Set<String>>,
        bucketId: Long,
        present: Boolean,
    ) {
        dataStore.edit { prefs ->
            val current = prefs[key].orEmpty().toMutableSet()
            if (present) current.add(bucketId.toString()) else current.remove(bucketId.toString())
            prefs[key] = current
        }
    }

    private companion object {
        val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("theme_use_dynamic_color")
        val KEY_PALETTE = stringPreferencesKey("theme_palette")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_AMOLED_PURE_BLACK = booleanPreferencesKey("theme_amoled_pure_black")
        val KEY_USE_SYSTEM_FONT = booleanPreferencesKey("theme_use_system_font")
        val KEY_GRID_DENSITY = stringPreferencesKey("grid_density_mode")
        val KEY_ALBUM_SORT = stringPreferencesKey("album_sort_order")
        val KEY_VIDEO_MUTED = booleanPreferencesKey("video_default_muted")
        val KEY_VIDEO_AUTO_PLAY = booleanPreferencesKey("video_auto_play")
        val KEY_HIDDEN_BUCKETS = stringSetPreferencesKey("hidden_bucket_ids")
        val KEY_PINNED_BUCKETS = stringSetPreferencesKey("pinned_bucket_ids")
        val KEY_TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val KEY_STRIP_EXIF_ON_SHARE = booleanPreferencesKey("strip_exif_on_share")
        val KEY_STACK_SIMILAR_PHOTOS = booleanPreferencesKey("stack_similar_photos")
        val KEY_PENDING_EXPIRED_TRASH_COUNT = intPreferencesKey("pending_expired_trash_count")
        val KEY_ONLINE_MAP_TILES = booleanPreferencesKey("online_map_tiles_enabled")
        val KEY_LOCAL_AI_ENABLED = booleanPreferencesKey("local_ai_indexing_enabled")
        val KEY_AI_REQUIRE_CHARGING = booleanPreferencesKey("ai_require_charging")
        val KEY_AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }
}
