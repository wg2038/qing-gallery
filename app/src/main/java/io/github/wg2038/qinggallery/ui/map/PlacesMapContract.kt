package io.github.wg2038.qinggallery.ui.map

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup
import io.github.wg2038.qinggallery.domain.usecase.MapPhotoCluster

enum class PlacesViewMode {
    MAP,
    LIST,
}

enum class MapTileLayerStyle {
    STANDARD,
    TOPO,
    DARK,
}

data class ActivePlacePreview(
    val title: String,
    val subtitle: String?,
    val items: List<MediaItem>,
    val centerLat: Double? = null,
    val centerLon: Double? = null,
)

data class PlacesMapUiState(
    val viewMode: PlacesViewMode = PlacesViewMode.MAP,
    val layerStyle: MapTileLayerStyle = MapTileLayerStyle.STANDARD,
    val onlineTilesEnabled: Boolean = true,
    val currentZoom: Double = 4.2,
    val clusters: List<MapPhotoCluster> = emptyList(),
    val cityPlaces: List<CityPlaceGroup> = emptyList(),
    val totalGeotaggedCount: Int = 0,
    val hasMediaLocationPermission: Boolean = false,
    val activePreview: ActivePlacePreview? = null,
    val isScanning: Boolean = false,
) : UiState

sealed interface PlacesMapIntent : UiIntent {
    data class SelectViewMode(val mode: PlacesViewMode) : PlacesMapIntent
    data class SelectLayerStyle(val style: MapTileLayerStyle) : PlacesMapIntent
    data class SetOnlineTilesEnabled(val enabled: Boolean) : PlacesMapIntent
    data class UpdateZoom(val zoom: Double) : PlacesMapIntent
    data class OpenCluster(val cluster: MapPhotoCluster) : PlacesMapIntent
    data class OpenCityGroup(val group: CityPlaceGroup) : PlacesMapIntent
    data object DismissPreview : PlacesMapIntent
    data class TriggerLocationScan(val resetMissing: Boolean = false) : PlacesMapIntent
    data object RefreshLocationPermission : PlacesMapIntent
    data class OpenMediaViewer(val mediaId: Long) : PlacesMapIntent
}

sealed interface PlacesMapEffect : UiEffect {
    data class NavigateToViewer(val mediaId: Long) : PlacesMapEffect
    data class ScheduleLocationScan(val resetMissing: Boolean) : PlacesMapEffect
}
