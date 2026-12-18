package io.github.wg2038.qinggallery.ui.navigation

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Context
import android.content.res.Resources
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.compose.ui.platform.LocalLocale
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
import io.github.wg2038.qinggallery.ui.moments.MomentsRouteScreen
import io.github.wg2038.qinggallery.ui.moments.MomentsViewModel
import io.github.wg2038.qinggallery.ui.moments.memoryStoryTitle
import io.github.wg2038.qinggallery.ui.moments.yearCapsuleTitle
import io.github.wg2038.qinggallery.ui.settings.SettingsScreen
import io.github.wg2038.qinggallery.ui.settings.SettingsViewModel

internal fun NavGraphBuilder.addSecondaryDestinationRoutes(
    navController: NavHostController,
    appContainer: QingAppContainer,
    appContext: Context,
    resources: Resources,
    onOpenMediaViewer: (mediaId: Long, scope: String) -> Unit,
) {
    composable(QingRoute.SEARCH) { entry ->
        val momentsViewModel = qingViewModel(key = QingRoute.SEARCH) {
            MomentsViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                preferencesRepository = appContainer.preferencesRepository,
                dispatchers = appContainer.dispatchers,
                fallbackCityLabelRes = R.string.map_unknown_city,
                rediscoverSession = appContainer.momentsRediscoverSession,
            )
        }
        val locale = LocalLocale.current.platformLocale
        fun openMemoryCollection(ids: List<Long>, title: String) {
            if (ids.isEmpty()) return
            val scopeKey = appContainer.memoryScopeRegistry.register(ids)
            navController.navigateSingleTop(
                QingRoute.collectionDetail(
                    target = CollectionTarget.MEMORY_IDS,
                    bucketId = -1L,
                    title = title,
                    scopeKey = scopeKey,
                    memoryIds = ids.take(MAX_PERSISTED_MEMORY_ROUTE_IDS),
                ),
            )
        }
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            MomentsRouteScreen(
                viewModel = momentsViewModel,
                onOpenStory = { story ->
                    openMemoryCollection(
                        ids = story.items.map { it.id },
                        title = memoryStoryTitle(resources, locale, story),
                    )
                },
                onOpenYearCapsule = { capsule ->
                    openMemoryCollection(
                        ids = capsule.items.map { it.id },
                        title = yearCapsuleTitle(resources, capsule.year),
                    )
                },
                onOpenRediscoverMedia = { mediaId, ids ->
                    onOpenMediaViewer(mediaId, "ids_${ids.joinToString(",")}")
                },
            )
        }
    }

    composable(QingRoute.SETTINGS) { entry ->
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
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            SettingsScreen(
                viewModel = settingsViewModel,
                onNavigateBack = { navController.popOverlayEntrySafely(entry.id) },
                onOpenAbout = { navController.navigateSingleTop(QingRoute.ABOUT) },
                hasUpdateBadge = hasUpdateBadge,
            )
        }
    }

    composable(QingRoute.ABOUT) { entry ->
        val aboutViewModel = qingViewModel(key = QingRoute.ABOUT) {
            AboutViewModel(
                updateChecker = appContainer.updateChecker,
                updateManager = appContainer.updateManager,
                authorAvatarStore = appContainer.authorAvatarStore,
                initialAvailableUpdate = appContainer.availableUpdate.value,
                onUpdateCheckResult = appContainer::publishUpdateCheckResult,
            )
        }
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            AboutScreen(
                viewModel = aboutViewModel,
                onNavigateBack = { navController.popOverlayEntrySafely(entry.id) },
                onOpenUpdateLog = { navController.navigateSingleTop(QingRoute.UPDATE_LOG) },
                onOpenLicenses = { navController.navigateSingleTop(QingRoute.LICENSES) },
            )
        }
    }

    composable(QingRoute.LICENSES) { entry ->
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            LicensesScreen(onNavigateBack = { navController.popOverlayEntrySafely(entry.id) })
        }
    }

    composable(QingRoute.UPDATE_LOG) { entry ->
        val updateLogViewModel = qingViewModel(key = QingRoute.UPDATE_LOG) {
            UpdateLogViewModel(
                updateChecker = appContainer.updateChecker,
                authorAvatarStore = appContainer.authorAvatarStore,
            )
        }
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            UpdateLogScreen(
                viewModel = updateLogViewModel,
                onNavigateBack = { navController.popOverlayEntrySafely(entry.id) },
            )
        }
    }

    composable(QingRoute.PLACES_MAP) { entry ->
        val placesViewModel = qingViewModel(key = QingRoute.PLACES_MAP) {
            PlacesMapViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                fallbackCityLabelRes = R.string.map_unknown_city,
                dispatchers = appContainer.dispatchers,
                hiddenBucketIds = appContainer.preferencesRepository.hiddenBucketIds,
            )
        }
        QingPredictiveBackRouteContainer(
            onImmediateBack = { navController.popOverlayEntrySafely(entry.id) },
        ) {
            PlacesMapScreen(
                viewModel = placesViewModel,
                onNavigateBack = { navController.popOverlayEntrySafely(entry.id) },
                onOpenCityMedia = { placeKey, cityTitle ->
                    navController.navigateSingleTop(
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

private const val MAX_PERSISTED_MEMORY_ROUTE_IDS = 200
