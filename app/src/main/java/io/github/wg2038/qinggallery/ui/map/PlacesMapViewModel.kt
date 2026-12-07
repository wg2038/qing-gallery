package io.github.wg2038.qinggallery.ui.map

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Coordinates pure offline city/place grouping and background EXIF coordinate scanning.
 */
class PlacesMapViewModel(
    private val appContext: Context,
    mediaRepository: MediaRepository,
    private val defaultFallbackCityLabel: String,
    dispatchers: DispatcherProvider,
) : MviViewModel<PlacesMapUiState, PlacesMapIntent, PlacesMapEffect>(
    PlacesMapUiState(
        hasMediaLocationPermission = MediaPermissionChecker.hasMediaLocationPermission(appContext),
    ),
) {
    init {
        mediaRepository.observeGeotaggedMedia()
            .map { geotaggedMedia ->
                val cities = LocationClusterUseCase.buildCityPlaces(
                    items = geotaggedMedia,
                    coordinateFallbackTitle = defaultFallbackCityLabel,
                )
                val totalGeoCount = geotaggedMedia.count {
                    !it.isTrashed && (
                        !it.locationLabel.isNullOrBlank() ||
                            LocationNormalizer.isValidCoordinate(it.latitude, it.longitude)
                        )
                }
                cities to totalGeoCount
            }
            .flowOn(dispatchers.default)
            .onEach { (cities, totalGeoCount) ->
                setState {
                    copy(
                        cityPlaces = cities,
                        totalGeotaggedCount = totalGeoCount,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: PlacesMapIntent) {
        when (intent) {
            is PlacesMapIntent.OpenCityGroup -> {
                sendEffect(
                    PlacesMapEffect.NavigateToCityMedia(
                        placeKey = intent.group.id,
                        cityTitle = intent.group.cityName,
                    ),
                )
            }

            is PlacesMapIntent.TriggerLocationScan -> {
                setState { copy(isScanning = true) }
                sendEffect(PlacesMapEffect.ScheduleLocationScan(intent.resetMissing))
                viewModelScope.launch {
                    delay(1800L)
                    setState { copy(isScanning = false) }
                }
            }

            PlacesMapIntent.RefreshLocationPermission -> {
                val wasGranted = currentState.hasMediaLocationPermission
                val granted = MediaPermissionChecker.hasMediaLocationPermission(appContext)
                setState { copy(hasMediaLocationPermission = granted) }
                if (!wasGranted && granted) {
                    onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
                }
            }
        }
    }
}
