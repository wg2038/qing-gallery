package io.github.wg2038.qinggallery.ui.navigation

import android.content.Context
import android.content.res.Resources
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.ui.about.AboutScreen
import io.github.wg2038.qinggallery.ui.about.AboutViewModel
import io.github.wg2038.qinggallery.ui.about.UpdateLogScreen
import io.github.wg2038.qinggallery.ui.about.UpdateLogViewModel
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.map.PlacesMapScreen
import io.github.wg2038.qinggallery.ui.map.PlacesMapViewModel
import io.github.wg2038.qinggallery.ui.search.SearchRouteScreen
import io.github.wg2038.qinggallery.ui.search.SearchViewModel
import io.github.wg2038.qinggallery.ui.settings.SettingsScreen
import io.github.wg2038.qinggallery.ui.settings.SettingsViewModel
import io.github.wg2038.qinggallery.ui.vault.LockedVaultScreen
import io.github.wg2038.qinggallery.ui.vault.LockedVaultViewModel

internal fun NavGraphBuilder.addSecondaryDestinationRoutes(
    navController: NavHostController,
    appContainer: QingAppContainer,
    appContext: Context,
    resources: Resources,
) {
    composable(QingRoute.SEARCH) {
        val searchViewModel = qingViewModel(key = QingRoute.SEARCH) {
            SearchViewModel(
                mediaRepository = appContainer.mediaRepository,
                aiRepository = appContainer.aiRepository,
                preferencesRepository = appContainer.preferencesRepository,
                dispatchers = appContainer.dispatchers,
            )
        }
        SearchRouteScreen(
            viewModel = searchViewModel,
            onNavigateBack = { navController.popBackStack() },
            onOpenMediaViewer = { mediaId ->
                navController.navigate(QingRoute.viewer(mediaId, "all"))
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
            onOpenPlacesMap = { navController.navigate(QingRoute.PLACES_MAP) },
            onOpenPeopleDirectory = { navController.navigate(QingToolboxRoute.PEOPLE_DIRECTORY) },
            onOpenPersonDetail = { clusterId ->
                navController.navigate(QingToolboxRoute.personDetail(clusterId))
            },
        )
    }

    composable(QingRoute.SETTINGS) {
        val settingsViewModel = qingViewModel(key = QingRoute.SETTINGS) {
            SettingsViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                preferencesRepository = appContainer.preferencesRepository,
                securityStore = appContainer.securityPreferencesStore,
                dispatchers = appContainer.dispatchers,
            )
        }
        SettingsScreen(
            viewModel = settingsViewModel,
            onNavigateBack = { navController.popBackStack() },
            onOpenLockedVault = { navController.navigate(QingRoute.LOCKED_VAULT) },
            onOpenPeopleDirectory = { navController.navigate(QingToolboxRoute.PEOPLE_DIRECTORY) },
            onOpenAbout = { navController.navigate(QingRoute.ABOUT) },
        )
    }

    composable(QingRoute.ABOUT) {
        val aboutViewModel = qingViewModel(key = QingRoute.ABOUT) {
            AboutViewModel(
                updateChecker = appContainer.updateChecker,
                updateManager = appContainer.updateManager,
            )
        }
        AboutScreen(
            viewModel = aboutViewModel,
            onNavigateBack = { navController.popBackStack() },
            onOpenUpdateLog = { navController.navigate(QingRoute.UPDATE_LOG) },
        )
    }

    composable(QingRoute.UPDATE_LOG) {
        val updateLogViewModel = qingViewModel(key = QingRoute.UPDATE_LOG) {
            UpdateLogViewModel(updateChecker = appContainer.updateChecker)
        }
        UpdateLogScreen(
            viewModel = updateLogViewModel,
            onNavigateBack = { navController.popBackStack() },
        )
    }

    composable(QingRoute.LOCKED_VAULT) {
        val vaultViewModel = qingViewModel(key = QingRoute.LOCKED_VAULT) {
            LockedVaultViewModel(
                appContext = appContext,
                vaultRepository = appContainer.lockedVaultRepository,
                mediaRepository = appContainer.mediaRepository,
                securityStore = appContainer.securityPreferencesStore,
            )
        }
        LockedVaultScreen(
            viewModel = vaultViewModel,
            vaultRepository = appContainer.lockedVaultRepository,
            keyProvider = appContainer.keystoreVaultKeyProvider,
            onNavigateBack = { navController.popBackStack() },
        )
    }

    composable(QingRoute.PLACES_MAP) {
        val placesFallback = resources.getString(R.string.map_unknown_city)
        val placesViewModel = qingViewModel(key = QingRoute.PLACES_MAP) {
            PlacesMapViewModel(
                appContext = appContext,
                mediaRepository = appContainer.mediaRepository,
                preferencesRepository = appContainer.preferencesRepository,
                defaultFallbackCityLabel = placesFallback,
                dispatchers = appContainer.dispatchers,
            )
        }
        PlacesMapScreen(
            viewModel = placesViewModel,
            onNavigateBack = { navController.popBackStack() },
            onOpenMediaViewer = { mediaId ->
                navController.navigate(QingRoute.viewer(mediaId, "all"))
            },
        )
    }
}
