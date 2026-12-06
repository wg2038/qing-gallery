package io.github.wg2038.qinggallery.ui.map

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup

data class PlacesMapUiState(
    val cityPlaces: List<CityPlaceGroup> = emptyList(),
    val totalGeotaggedCount: Int = 0,
    val hasMediaLocationPermission: Boolean = false,
    val isScanning: Boolean = false,
) : UiState

sealed interface PlacesMapIntent : UiIntent {
    data class OpenCityGroup(val group: CityPlaceGroup) : PlacesMapIntent
    data class TriggerLocationScan(val resetMissing: Boolean = false) : PlacesMapIntent
    data object RefreshLocationPermission : PlacesMapIntent
}

sealed interface PlacesMapEffect : UiEffect {
    data class NavigateToCityMedia(val placeKey: String, val cityTitle: String) : PlacesMapEffect
    data class ScheduleLocationScan(val resetMissing: Boolean) : PlacesMapEffect
}
