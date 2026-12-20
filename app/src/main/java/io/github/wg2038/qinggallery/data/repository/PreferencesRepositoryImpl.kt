package io.github.wg2038.qinggallery.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.AlbumGridColumns
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
import io.github.wg2038.qinggallery.domain.model.UserGallerySettings
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.IOException

internal fun qingPreferencesCorruptionHandler(): ReplaceFileCorruptionHandler<Preferences> =
    ReplaceFileCorruptionHandler { emptyPreferences() }

private val Context.qingDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qing_gallery_prefs",
    corruptionHandler = qingPreferencesCorruptionHandler(),
)

class PreferencesRepositoryImpl internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val onHiddenBucketsChanged: (Set<Long>) -> Unit = {},
) : PreferencesRepository {

    constructor(
        context: Context,
        onHiddenBucketsChanged: (Set<Long>) -> Unit = {},
    ) : this(
        dataStore = context.applicationContext.qingDataStore,
        onHiddenBucketsChanged = onHiddenBucketsChanged,
    )

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                migrateLegacyPaletteDefault()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Best-effort one-time migration: a DataStore IO failure here
                // must never crash startup. The migrated flag stays unset, so
                // the next launch simply retries.
            }
        }
    }

    /**
     * The curated list was reordered, so the palette that used to be the implicit default is no
     * longer first. Anyone who never picked one explicitly moves to the current default once.
     */
    private suspend fun migrateLegacyPaletteDefault() {
        dataStore.edit { prefs ->
            if (prefs[KEY_PALETTE_DEFAULT_MIGRATED] == true) return@edit
            if (prefs[KEY_PALETTE] == PaletteDefaultMigration.LEGACY_DEFAULT_NAME) {
                prefs[KEY_PALETTE] = QingThemeConfig().palette.name
            }
            prefs[KEY_PALETTE_DEFAULT_MIGRATED] = true
        }
    }

    override val settings: Flow<UserGallerySettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
        val palette = PaletteDefaultMigration.resolve(
            storedName = prefs[KEY_PALETTE],
            alreadyMigrated = prefs[KEY_PALETTE_DEFAULT_MIGRATED] == true,
        )

        val themeMode = prefs[KEY_THEME_MODE]?.let { name ->
            QingThemeMode.entries.firstOrNull { it.name == name }
        } ?: QingThemeMode.SYSTEM

        val gridDensity = prefs[KEY_GRID_DENSITY]?.let { name ->
            GridDensityMode.entries.firstOrNull { it.name == name }
        } ?: GridDensityMode.STANDARD_3

        val albumGridColumns = AlbumGridColumns.fromColumns(prefs[KEY_ALBUM_GRID_COLUMNS])
        val albumDetailGridDensity = prefs[KEY_ALBUM_DETAIL_GRID_DENSITY]?.let { name ->
            GridDensityMode.entries.firstOrNull { it.name == name }
        } ?: GridDensityMode.STANDARD_3

        UserGallerySettings(
            themeConfig = QingThemeConfig(
                useDynamicColor = prefs[KEY_USE_DYNAMIC_COLOR] ?: true,
                palette = palette,
                themeMode = themeMode,
                amoledPureBlack = prefs[KEY_AMOLED_PURE_BLACK] ?: false,
                useSystemFont = prefs[KEY_USE_SYSTEM_FONT] ?: false,
            ),
            gridDensityMode = gridDensity,
            albumGridColumns = albumGridColumns,
            albumDetailGridDensity = albumDetailGridDensity,
            videoDefaultMuted = prefs[KEY_VIDEO_MUTED] ?: true,
            videoAutoPlay = prefs[KEY_VIDEO_AUTO_PLAY] ?: true,
            pinnedBucketIds = prefs[KEY_PINNED_BUCKETS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            hiddenBucketIds = prefs[KEY_HIDDEN_BUCKETS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet(),
            trashRetentionDays = prefs[KEY_TRASH_RETENTION_DAYS] ?: 30,
            stripExifOnShare = prefs[KEY_STRIP_EXIF_ON_SHARE] ?: true,
        )
    }

    override val themeConfig: Flow<QingThemeConfig> = settings.map { it.themeConfig }.distinctUntilChanged()
    override val gridDensityMode: Flow<GridDensityMode> = settings.map { it.gridDensityMode }.distinctUntilChanged()
    override val albumGridColumns: Flow<AlbumGridColumns> = settings.map { it.albumGridColumns }.distinctUntilChanged()
    override val albumDetailGridDensity: Flow<GridDensityMode> =
        settings.map { it.albumDetailGridDensity }.distinctUntilChanged()
    override val hiddenBucketIds: Flow<Set<Long>> = settings.map { it.hiddenBucketIds }.distinctUntilChanged()
    override val pinnedBucketIds: Flow<Set<Long>> = settings.map { it.pinnedBucketIds }.distinctUntilChanged()
    override val videoDefaultMuted: Flow<Boolean> = settings.map { it.videoDefaultMuted }.distinctUntilChanged()
    override val videoAutoPlay: Flow<Boolean> = settings.map { it.videoAutoPlay }.distinctUntilChanged()
    override val trashRetentionDays: Flow<Int> = settings.map { it.trashRetentionDays }.distinctUntilChanged()
    override val stripExifOnShare: Flow<Boolean> = settings.map { it.stripExifOnShare }.distinctUntilChanged()

    override suspend fun setThemeConfig(config: QingThemeConfig) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_DYNAMIC_COLOR] = config.useDynamicColor
            prefs[KEY_PALETTE] = config.palette.name
            prefs[KEY_THEME_MODE] = config.themeMode.name
            prefs[KEY_AMOLED_PURE_BLACK] = config.amoledPureBlack
            prefs[KEY_USE_SYSTEM_FONT] = config.useSystemFont
            // An explicit user choice settles the legacy-palette question: the
            // init migration must never overwrite it when the two edits race.
            prefs[KEY_PALETTE_DEFAULT_MIGRATED] = true
        }
    }

    override suspend fun setGridDensityMode(mode: GridDensityMode) {
        dataStore.edit { prefs ->
            prefs[KEY_GRID_DENSITY] = mode.name
        }
    }

    override suspend fun setAlbumGridColumns(columns: AlbumGridColumns) {
        dataStore.edit { prefs ->
            prefs[KEY_ALBUM_GRID_COLUMNS] = columns.columns
        }
    }

    override suspend fun setAlbumDetailGridDensity(mode: GridDensityMode) {
        dataStore.edit { prefs ->
            prefs[KEY_ALBUM_DETAIL_GRID_DENSITY] = mode.name
        }
    }

    override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
        val updated = updateIdSet(KEY_HIDDEN_BUCKETS, bucketId, hidden)
        val hiddenIds = updated[KEY_HIDDEN_BUCKETS]
            ?.mapNotNullTo(HashSet()) { it.toLongOrNull() }
            ?: emptySet()
        onHiddenBucketsChanged(hiddenIds)
    }

    override suspend fun setBucketPinned(bucketId: Long, pinned: Boolean) {
        updateIdSet(KEY_PINNED_BUCKETS, bucketId, pinned)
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

    private suspend fun updateIdSet(
        key: Preferences.Key<Set<String>>,
        bucketId: Long,
        present: Boolean,
    ): Preferences = dataStore.edit { prefs ->
        val current = prefs[key].orEmpty().toMutableSet()
        if (present) current.add(bucketId.toString()) else current.remove(bucketId.toString())
        prefs[key] = current
    }

    private companion object {
        val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("theme_use_dynamic_color")
        val KEY_PALETTE = stringPreferencesKey("theme_palette")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_AMOLED_PURE_BLACK = booleanPreferencesKey("theme_amoled_pure_black")
        val KEY_USE_SYSTEM_FONT = booleanPreferencesKey("theme_use_system_font")
        val KEY_GRID_DENSITY = stringPreferencesKey("grid_density_mode")
        val KEY_ALBUM_GRID_COLUMNS = intPreferencesKey("album_grid_columns")
        val KEY_ALBUM_DETAIL_GRID_DENSITY = stringPreferencesKey("album_detail_grid_density")
        val KEY_VIDEO_MUTED = booleanPreferencesKey("video_default_muted")
        val KEY_VIDEO_AUTO_PLAY = booleanPreferencesKey("video_auto_play")
        val KEY_HIDDEN_BUCKETS = stringSetPreferencesKey("hidden_bucket_ids")
        val KEY_PINNED_BUCKETS = stringSetPreferencesKey("pinned_bucket_ids")
        val KEY_TRASH_RETENTION_DAYS = intPreferencesKey("trash_retention_days")
        val KEY_STRIP_EXIF_ON_SHARE = booleanPreferencesKey("strip_exif_on_share")
        val KEY_PALETTE_DEFAULT_MIGRATED = booleanPreferencesKey("theme_palette_default_migrated")
    }
}
