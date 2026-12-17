package io.github.wg2038.qinggallery.ui.moments

import androidx.compose.runtime.Immutable
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.usecase.MemoryStory
import io.github.wg2038.qinggallery.domain.usecase.YearCapsule

@Immutable
data class MomentsUiState(
    val isLoading: Boolean = true,
    val stories: List<MemoryStory> = emptyList(),
    val rediscover: List<MediaItem> = emptyList(),
    val yearCapsules: List<YearCapsule> = emptyList(),
) : UiState

sealed interface MomentsIntent : UiIntent

sealed interface MomentsEffect : UiEffect
