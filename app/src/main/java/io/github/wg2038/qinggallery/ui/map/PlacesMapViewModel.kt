package io.github.wg2038.qinggallery.ui.map

import android.content.Context
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.repository.PreferencesRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * Coordinates footprint map clustering, offline city grouping, online/offline tile switches,
 * and background reverse-geocoding triggers.
 */
class PlacesMapViewModel(
    private val appContext: Context,
    private val mediaRepository: MediaRepository,
    private val preferencesRepository: PreferencesRepository,
    private val defaultFallbackCityLabel: String,
    private val initialPlaceFilter: String? = null,
    dispatchers: DispatcherProvider,
) : MviViewModel<PlacesMapUiState, PlacesMapIntent, PlacesMapEffect>(
    PlacesMapUiState(
        hasMediaLocationPermission = MediaPermissionChecker.hasMediaLocationPermission(appContext),
    ),
) {
    private val zoomFlow = MutableStateFlow(currentState.currentZoom)
    private var initialFilterApplied = false
    private var initialModeInitialized = false

    init {
        combine(
            mediaRepository.observeAllIndexedMedia(),
            preferencesRepository.settings,
            zoomFlow,
        ) { allMedia, settings, zoom ->
            val clusters = LocationClusterUseCase.clusterForZoom(allMedia, zoom)
            val cities = LocationClusterUseCase.buildCityPlaces(
                items = allMedia,
                coordinateFallbackTitle = defaultFallbackCityLabel,
            )
            val totalGeoCount = allMedia.count {
                !it.isTrashed && (
                    !it.locationLabel.isNullOrBlank() ||
                        LocationNormalizer.isValidCoordinate(it.latitude, it.longitude)
                    )
            }
            Triple(clusters, cities, settings.onlineMapTilesEnabled to totalGeoCount)
        }
            .flowOn(dispatchers.default)
            .onEach { (clusters, cities, onlineAndCount) ->
                val (onlineEnabled, totalGeoCount) = onlineAndCount
                val matchedCity = if (!initialFilterApplied && !initialPlaceFilter.isNullOrBlank()) {
                    cities.firstOrNull {
                        it.cityName.contains(initialPlaceFilter, ignoreCase = true) ||
                            (it.subtitle?.contains(initialPlaceFilter, ignoreCase = true) == true)
                    }
                } else {
                    null
                }
                if (!initialFilterApplied && cities.isNotEmpty()) {
                    initialFilterApplied = true
                }
                val resolvedMode = if (!initialModeInitialized) {
                    initialModeInitialized = true
                    if (!onlineEnabled && matchedCity == null) PlacesViewMode.LIST else currentState.viewMode
                } else {
                    currentState.viewMode
                }

                setState {
                    copy(
                        viewMode = resolvedMode,
                        onlineTilesEnabled = onlineEnabled,
                        clusters = clusters,
                        cityPlaces = cities,
                        totalGeotaggedCount = totalGeoCount,
                        activePreview = matchedCity?.let {
                            ActivePlacePreview(
                                title = it.cityName,
                                subtitle = it.subtitle,
                                items = it.items,
                                centerLat = it.centerLat,
                                centerLon = it.centerLon,
                            )
                        } ?: activePreview,
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    override fun onIntent(intent: PlacesMapIntent) {
        when (intent) {
            is PlacesMapIntent.SelectViewMode -> setState { copy(viewMode = intent.mode) }
            is PlacesMapIntent.SelectLayerStyle -> setState { copy(layerStyle = intent.style) }
            is PlacesMapIntent.SetOnlineTilesEnabled -> {
                viewModelScope.launch {
                    preferencesRepository.setOnlineMapTilesEnabled(intent.enabled)
                }
            }
            is PlacesMapIntent.UpdateZoom -> {
                zoomFlow.value = intent.zoom
                setState { copy(currentZoom = intent.zoom) }
            }
            is PlacesMapIntent.OpenCluster -> {
                setState {
                    copy(
                        activePreview = ActivePlacePreview(
                            title = intent.cluster.label,
                            subtitle = null,
                            items = intent.cluster.items,
                            centerLat = intent.cluster.centerLat,
                            centerLon = intent.cluster.centerLon,
                        ),
                    )
                }
            }
            is PlacesMapIntent.OpenCityGroup -> {
                setState {
                    copy(
                        activePreview = ActivePlacePreview(
                            title = intent.group.cityName,
                            subtitle = intent.group.subtitle,
                            items = intent.group.items,
                            centerLat = intent.group.centerLat,
                            centerLon = intent.group.centerLon,
                        ),
                    )
                }
            }
            PlacesMapIntent.DismissPreview -> setState { copy(activePreview = null) }
            is PlacesMapIntent.TriggerLocationScan -> {
                setState { copy(isScanning = true) }
                sendEffect(PlacesMapEffect.ScheduleLocationScan(intent.resetMissing))
                viewModelScope.launch {
                    delay(1800L)
                    setState { copy(isScanning = false) }
                }
            }
            PlacesMapIntent.RefreshLocationPermission -> {
                val granted = MediaPermissionChecker.hasMediaLocationPermission(appContext)
                setState { copy(hasMediaLocationPermission = granted) }
                if (granted) {
                    onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
                }
            }
            is PlacesMapIntent.OpenMediaViewer -> {
                sendEffect(PlacesMapEffect.NavigateToViewer(intent.mediaId))
            }
        }
    }
}
