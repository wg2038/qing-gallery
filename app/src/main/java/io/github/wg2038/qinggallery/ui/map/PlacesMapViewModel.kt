package io.github.wg2038.qinggallery.ui.map

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Coordinates pure offline city/place grouping and background EXIF coordinate scanning.
 */
class PlacesMapViewModel(
    private val appContext: Context,
    mediaRepository: MediaRepository,
    @param:StringRes private val fallbackCityLabelRes: Int,
    dispatchers: DispatcherProvider,
    locationScanRunning: Flow<Boolean> = ReverseGeocodeWorker.observeRunning(appContext),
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
                    // Resolved per emission so a language switch does not leave stale labels behind.
                    coordinateFallbackTitle = appContext.getString(fallbackCityLabelRes),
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

        // Scanning is a real WorkManager fact, not a timed placeholder: the indicator follows
        // the worker (or gated retry chain) until it finishes.
        locationScanRunning
            .onEach { running -> setState { copy(isScanning = running) } }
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
                // Enter the scanning state synchronously instead of waiting for WorkManager to
                // report RUNNING: that gap is where the empty state used to flash for a frame
                // or two before the first city rows landed.
                setState { copy(isScanning = true) }
                sendEffect(PlacesMapEffect.ScheduleLocationScan(intent.resetMissing))
            }

            PlacesMapIntent.RefreshLocationPermission -> {
                val wasGranted = currentState.hasMediaLocationPermission
                val granted = MediaPermissionChecker.hasMediaLocationPermission(appContext)
                // The grant transition and the scanning flag land in the same state update, so
                // the first frame after leaving the grant view is already the scanning state
                // rather than a flicker of the empty state while the worker spins up.
                val justGranted = !wasGranted && granted
                val nextScanning = if (justGranted) true else currentState.isScanning
                setState {
                    copy(
                        hasMediaLocationPermission = granted,
                        isScanning = nextScanning,
                    )
                }
                if (justGranted) {
                    onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
                }
            }
        }
    }
}
