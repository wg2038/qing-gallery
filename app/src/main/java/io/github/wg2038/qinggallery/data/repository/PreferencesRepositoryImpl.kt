package io.github.wg2038.qinggallery.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.wg2038.qinggallery.core.designsystem.theme.QingSeedPalette
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeConfig
import io.github.wg2038.qinggallery.core.designsystem.theme.QingThemeMode
import io.github.wg2038.qinggallery.domain.model.GridDensityMode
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

    override val themeConfig: Flow<QingThemeConfig> = dataStore.data.map { prefs ->
        val palette = prefs[KEY_PALETTE]?.let { name ->
            QingSeedPalette.entries.firstOrNull { it.name == name }
        } ?: QingSeedPalette.QingSky

        val themeMode = prefs[KEY_THEME_MODE]?.let { name ->
            QingThemeMode.entries.firstOrNull { it.name == name }
        } ?: QingThemeMode.SYSTEM

        QingThemeConfig(
            useDynamicColor = prefs[KEY_USE_DYNAMIC_COLOR] ?: true,
            palette = palette,
            themeMode = themeMode,
            amoledPureBlack = prefs[KEY_AMOLED_PURE_BLACK] ?: false,
        )
    }

    override val gridDensityMode: Flow<GridDensityMode> = dataStore.data.map { prefs ->
        prefs[KEY_GRID_DENSITY]?.let { name ->
            GridDensityMode.entries.firstOrNull { it.name == name }
        } ?: GridDensityMode.STANDARD_3
    }

    override val hiddenBucketIds: Flow<Set<Long>> = dataStore.data.map { prefs ->
        prefs[KEY_HIDDEN_BUCKETS]
            .orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .toSet()
    }

    override suspend fun setThemeConfig(config: QingThemeConfig) {
        dataStore.edit { prefs ->
            prefs[KEY_USE_DYNAMIC_COLOR] = config.useDynamicColor
            prefs[KEY_PALETTE] = config.palette.name
            prefs[KEY_THEME_MODE] = config.themeMode.name
            prefs[KEY_AMOLED_PURE_BLACK] = config.amoledPureBlack
        }
    }

    override suspend fun setGridDensityMode(mode: GridDensityMode) {
        dataStore.edit { prefs ->
            prefs[KEY_GRID_DENSITY] = mode.name
        }
    }

    override suspend fun setBucketHidden(bucketId: Long, hidden: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_HIDDEN_BUCKETS].orEmpty().toMutableSet()
            if (hidden) {
                current.add(bucketId.toString())
            } else {
                current.remove(bucketId.toString())
            }
            prefs[KEY_HIDDEN_BUCKETS] = current
        }
    }

    private companion object {
        val KEY_USE_DYNAMIC_COLOR = booleanPreferencesKey("theme_use_dynamic_color")
        val KEY_PALETTE = stringPreferencesKey("theme_palette")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_AMOLED_PURE_BLACK = booleanPreferencesKey("theme_amoled_pure_black")
        val KEY_GRID_DENSITY = stringPreferencesKey("grid_density_mode")
        val KEY_HIDDEN_BUCKETS = stringSetPreferencesKey("hidden_bucket_ids")
    }
}
