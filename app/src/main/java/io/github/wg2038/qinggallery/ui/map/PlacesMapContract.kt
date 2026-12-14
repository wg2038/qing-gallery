package io.github.wg2038.qinggallery.ui.map

import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup

data class PlacesMapUiState(
    val cityPlaces: List<CityPlaceGroup> = emptyList(),
    val totalGeotaggedCount: Int = 0,
) : UiState

sealed interface PlacesMapIntent : UiIntent {
    data class OpenCityGroup(val group: CityPlaceGroup) : PlacesMapIntent
}

sealed interface PlacesMapEffect : UiEffect {
    data class NavigateToCityMedia(val placeKey: String, val cityTitle: String) : PlacesMapEffect
}
