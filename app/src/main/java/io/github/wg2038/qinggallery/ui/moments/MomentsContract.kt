package io.github.wg2038.qinggallery.ui.moments

import androidx.compose.runtime.Immutable
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.CityPlaceGroup

enum class MomentsHeroKind {
    ON_THIS_DAY,
    RECENT,
}

@Immutable
data class MomentsHero(
    val kind: MomentsHeroKind,
    val items: List<MediaItem>,
)

@Immutable
data class MomentsUiState(
    val isLoading: Boolean = true,
    val hero: MomentsHero? = null,
    val rediscover: List<MediaItem> = emptyList(),
    val places: List<CityPlaceGroup> = emptyList(),
) : UiState

sealed interface MomentsIntent : UiIntent

sealed interface MomentsEffect : UiEffect
