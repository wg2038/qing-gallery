package io.github.wg2038.qinggallery.ui.map

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import io.github.wg2038.qinggallery.core.dispatchers.DispatcherProvider
import io.github.wg2038.qinggallery.core.mvi.MviViewModel
import io.github.wg2038.qinggallery.domain.repository.MediaRepository
import io.github.wg2038.qinggallery.domain.usecase.LocationClusterUseCase
import io.github.wg2038.qinggallery.domain.usecase.LocationNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Coordinates pure offline city/place grouping from background-indexed EXIF coordinates.
 */
class PlacesMapViewModel(
    private val appContext: Context,
    mediaRepository: MediaRepository,
    @param:StringRes private val fallbackCityLabelRes: Int,
    dispatchers: DispatcherProvider,
    hiddenBucketIds: Flow<Set<Long>> = flowOf(emptySet()),
) : MviViewModel<PlacesMapUiState, PlacesMapIntent, PlacesMapEffect>(
    PlacesMapUiState(),
) {
    init {
        combine(
            mediaRepository.observeGeotaggedMedia(),
            hiddenBucketIds.distinctUntilChanged(),
        ) { geotaggedMedia, hiddenIds ->
            val visibleMedia = if (hiddenIds.isEmpty()) {
                geotaggedMedia
            } else {
                geotaggedMedia.filter { it.bucketId !in hiddenIds }
            }
            val cities = LocationClusterUseCase.buildCityPlaces(
                items = visibleMedia,
                // Resolved per emission so a language switch does not leave stale labels behind.
                coordinateFallbackTitle = appContext.getString(fallbackCityLabelRes),
            )
            val totalGeoCount = visibleMedia.count {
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
        }
    }
}
