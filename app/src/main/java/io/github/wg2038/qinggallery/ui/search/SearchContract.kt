package io.github.wg2038.qinggallery.ui.search

import androidx.compose.runtime.Immutable
import io.github.wg2038.qinggallery.core.mvi.UiEffect
import io.github.wg2038.qinggallery.core.mvi.UiIntent
import io.github.wg2038.qinggallery.core.mvi.UiState
import io.github.wg2038.qinggallery.domain.model.AlbumBucket
import io.github.wg2038.qinggallery.domain.model.MediaItem
import io.github.wg2038.qinggallery.domain.model.QuickCollectionSummary
import io.github.wg2038.qinggallery.domain.usecase.LocationCluster

/**
 * Immutable by contract: every field is replaced (never mutated) by the view model, so the screen and
 * its lazy items keep skipping while the discovery bundle or a live query lands.
 */
@Immutable
data class SearchUiState(
    val query: String = "",
    val selectedBucketId: Long? = null,
    val isSearchActive: Boolean = false,
    val results: List<MediaItem> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val locations: List<LocationCluster> = emptyList(),
    val categorySummaries: List<QuickCollectionSummary> = emptyList(),
    val quickDateChips: List<String> = emptyList(),
    val folderChips: List<AlbumBucket> = emptyList(),
) : UiState {
    val hasQuery: Boolean
        get() = query.isNotBlank() || selectedBucketId != null
}

sealed interface SearchIntent : UiIntent {
    data class QueryChanged(val query: String) : SearchIntent
    data class QuerySubmitted(val query: String) : SearchIntent
    data class ActiveChanged(val active: Boolean) : SearchIntent
    data object ClearQuery : SearchIntent
    data class ApplyPresetQuery(val query: String) : SearchIntent
    data class SelectBucketFilter(val bucketId: Long, val bucketName: String) : SearchIntent
}

sealed interface SearchEffect : UiEffect
