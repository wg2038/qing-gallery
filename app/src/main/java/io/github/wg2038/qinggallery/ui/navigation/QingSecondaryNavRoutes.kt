package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Context
import android.content.res.Resources
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingPredictiveBackRouteContainer
import io.github.wg2038.qinggallery.ui.about.AboutScreen
import io.github.wg2038.qinggallery.ui.about.AboutViewModel
import io.github.wg2038.qinggallery.ui.about.LicensesScreen
import io.github.wg2038.qinggallery.ui.about.UpdateLogScreen
import io.github.wg2038.qinggallery.ui.about.UpdateLogViewModel
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.map.PlacesMapScreen
import io.github.wg2038.qinggallery.ui.map.PlacesMapViewModel
import io.github.wg2038.qinggallery.ui.search.SearchRouteScreen
import io.github.wg2038.qinggallery.ui.search.SearchViewModel
import io.github.wg2038.qinggallery.ui.settings.SettingsScreen
import io.github.wg2038.qinggallery.ui.settings.SettingsViewModel
import java.util.Locale

internal fun NavGraphBuilder.addSecondaryDestinationRoutes(
    navController: NavHostController,
    appContainer: QingAppContainer,
    appContext: Context,
    resources: Resources,
    onOpenMediaViewer: (mediaId: Long, scope: String) -> Unit,
) {
    composable(QingRoute.SEARCH) {
        val searchViewModel = qingViewModel(key = QingRoute.SEARCH) {
            SearchViewModel(
                mediaRepository = appContainer.mediaRepository,
                preferencesRepository = appContainer.preferencesRepository,
                dispatchers = appContainer.dispatchers,
                appLocaleProvider = {
                    resources.configuration.locales
                        .let { if (it.isEmpty) Locale.getDefault() else it[0] }
                },
                quickSuggestionsProvider = {
                    resources.getStringArray(R.array.search_quick_suggestions).toList()
                },
            )
        }
        QingPredictiveBackRouteContainer {
            SearchRouteScreen(
                viewModel = searchViewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenMediaViewer = { mediaId ->
                    onOpenMediaViewer(mediaId, "timeline")
                },
                onOpenCategory = { type ->
                    val title = resources.getString(quickCollectionTitleRes(type))
                    navController.navigate(
                        QingRoute.collectionDetail(
                            target = CollectionTarget.fromQuickType(type),
                            bucketId = -1L,
                            title = title,
                        ),
                    )
                },
                onOpenFolder = { album ->
                    navController.navigate(
                        QingRoute.collectionDetail(
                            target = CollectionTarget.BUCKET,
                            bucketId = album.bucketId,
                            title = album.bucketName,
                        ),
                    )
                },
                onOpenSearchPreset = { query ->
                    navController.navigate(QingRoute.searchQuery(query = query, title = query))
                },
                onOpenPlacesMap = { navController.navigate(QingRoute.PLACES_MAP) },
            )
        }
    }

    composable(QingRoute.SETTINGS) {
        val settingsViewModel = qingViewModel(key = QingRoute.SETTINGS) {
            SettingsViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                preferencesRepository = appContainer.preferencesRepository,
                securityStore = appContainer.securityPreferencesStore,
                dispatchers = appContainer.dispatchers,
                initialSettings = appContainer.settingsSnapshot.value,
                initialPrivacySettings = appContainer.appLockManager.privacySettings.value,
            )
        }
        val hasUpdateBadge by appContainer.hasUpdateBadge.collectAsStateWithLifecycle()
        QingPredictiveBackRouteContainer {
            SettingsScreen(
                viewModel = settingsViewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenAbout = { navController.navigate(QingRoute.ABOUT) },
                hasUpdateBadge = hasUpdateBadge,
            )
        }
    }

    composable(QingRoute.ABOUT) {
        val aboutViewModel = qingViewModel(key = QingRoute.ABOUT) {
            AboutViewModel(
                updateChecker = appContainer.updateChecker,
                updateManager = appContainer.updateManager,
                authorAvatarStore = appContainer.authorAvatarStore,
                initialAvailableUpdate = appContainer.availableUpdate.value,
                onUpdateCheckResult = appContainer::publishUpdateCheckResult,
            )
        }
        QingPredictiveBackRouteContainer {
            AboutScreen(
                viewModel = aboutViewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenUpdateLog = { navController.navigate(QingRoute.UPDATE_LOG) },
                onOpenLicenses = { navController.navigate(QingRoute.LICENSES) },
            )
        }
    }

    composable(QingRoute.LICENSES) {
        QingPredictiveBackRouteContainer {
            LicensesScreen(onNavigateBack = { navController.popBackStack() })
        }
    }

    composable(QingRoute.UPDATE_LOG) {
        val updateLogViewModel = qingViewModel(key = QingRoute.UPDATE_LOG) {
            UpdateLogViewModel(
                updateChecker = appContainer.updateChecker,
                authorAvatarStore = appContainer.authorAvatarStore,
            )
        }
        QingPredictiveBackRouteContainer {
            UpdateLogScreen(
                viewModel = updateLogViewModel,
                onNavigateBack = { navController.popBackStack() },
            )
        }
    }

    composable(QingRoute.PLACES_MAP) {
        val placesViewModel = qingViewModel(key = QingRoute.PLACES_MAP) {
            PlacesMapViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                fallbackCityLabelRes = R.string.map_unknown_city,
                dispatchers = appContainer.dispatchers,
                hiddenBucketIds = appContainer.preferencesRepository.hiddenBucketIds,
            )
        }
        QingPredictiveBackRouteContainer {
            PlacesMapScreen(
                viewModel = placesViewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenCityMedia = { placeKey, cityTitle ->
                    navController.navigate(
                        QingRoute.collectionDetail(
                            target = CollectionTarget.PLACE,
                            bucketId = -1L,
                            title = cityTitle,
                            placeKey = placeKey,
                        ),
                    )
                },
            )
        }
    }
}
