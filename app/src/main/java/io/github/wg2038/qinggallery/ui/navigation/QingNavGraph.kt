package io.github.wg2038.qinggallery.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.wg2038.qinggallery.QingAppContainer
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.theme.QingMotionTokens
import io.github.wg2038.qinggallery.core.permission.MediaPermissionChecker
import io.github.wg2038.qinggallery.domain.model.MediaType
import io.github.wg2038.qinggallery.domain.model.QuickCollectionType
import io.github.wg2038.qinggallery.ui.collections.AlbumDetailScreen
import io.github.wg2038.qinggallery.ui.collections.AlbumDetailViewModel
import io.github.wg2038.qinggallery.ui.collections.CollectionTarget
import io.github.wg2038.qinggallery.ui.collections.CollectionsViewModel
import io.github.wg2038.qinggallery.ui.map.PlacesMapScreen
import io.github.wg2038.qinggallery.ui.map.PlacesMapViewModel
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingScreen
import io.github.wg2038.qinggallery.ui.onboarding.PermissionOnboardingViewModel
import io.github.wg2038.qinggallery.ui.photos.PhotosViewModel
import io.github.wg2038.qinggallery.ui.search.SearchViewModel
import io.github.wg2038.qinggallery.ui.settings.SettingsScreen
import io.github.wg2038.qinggallery.ui.settings.SettingsViewModel
import io.github.wg2038.qinggallery.ui.shell.QingMainShell
import io.github.wg2038.qinggallery.ui.vault.LockedVaultScreen
import io.github.wg2038.qinggallery.ui.vault.LockedVaultViewModel
import io.github.wg2038.qinggallery.ui.vault.VaultMoveCoordinator
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerScreen
import io.github.wg2038.qinggallery.ui.viewer.MediaViewerViewModel

object QingRoute {
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val SETTINGS = "settings"
    const val LOCKED_VAULT = "locked_vault"
    const val PLACES_MAP = "places_map"

    const val VIEWER_ARG_ID = "mediaId"
    const val VIEWER_ARG_SCOPE = "scope"
    const val VIEWER_PATTERN = "viewer/{$VIEWER_ARG_ID}?scope={$VIEWER_ARG_SCOPE}"

    const val DETAIL_ARG_TARGET = "target"
    const val DETAIL_ARG_BUCKET = "bucketId"
    const val DETAIL_ARG_TITLE = "title"
    const val DETAIL_PATTERN = "collection/{$DETAIL_ARG_TARGET}/{$DETAIL_ARG_BUCKET}?title={$DETAIL_ARG_TITLE}"

    fun viewer(mediaId: Long, scope: String = "timeline"): String =
        "viewer/$mediaId?scope=${Uri.encode(scope)}"

    fun collectionDetail(target: CollectionTarget, bucketId: Long, title: String): String =
        "collection/${target.name}/$bucketId?title=${Uri.encode(title)}"
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope =
    staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalAnimatedVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.qingSharedMedia(
    mediaId: Long,
    enabled: Boolean = true,
): Modifier {
    val sharedScope = LocalSharedTransitionScope.current
    val animatedScope = LocalAnimatedVisibilityScope.current
    if (!enabled || sharedScope == null || animatedScope == null) return this
    return with(sharedScope) {
        this@qingSharedMedia.sharedElement(
            sharedContentState = rememberSharedContentState(key = "media_$mediaId"),
            animatedVisibilityScope = animatedScope,
            boundsTransform = { _, _ -> QingMotionTokens.SharedBoundsSpring },
        )
    }
}

/**
 * Root navigation graph wrapped inside a [SharedTransitionLayout] connecting Onboarding,
 * Main Shell (Photos/Collections/Search), Album Detail, Fullscreen Viewer, and Settings.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun QingNavGraph(
    appContainer: QingAppContainer,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val navController = rememberNavController()
    val vaultMoveCoordinator = remember(appContainer) {
        VaultMoveCoordinator(
            appContext = context.applicationContext,
            securityStore = appContainer.securityPreferencesStore,
            vaultRepository = appContainer.lockedVaultRepository,
            mediaRepository = appContainer.mediaRepository,
            aiRepository = appContainer.aiRepository,
        )
    }
    val initialSnapshot = remember { MediaPermissionChecker.readSnapshot(context) }
    val startDestination = remember(initialSnapshot) {
        if (initialSnapshot.canBrowseLibrary) QingRoute.MAIN else QingRoute.ONBOARDING
    }

    SharedTransitionLayout(modifier = modifier) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = { fadeIn(QingMotionTokens.effectsDefault()) },
                exitTransition = { fadeOut(QingMotionTokens.effectsDefault()) },
                popEnterTransition = { fadeIn(QingMotionTokens.effectsDefault()) },
                popExitTransition = { fadeOut(QingMotionTokens.effectsDefault()) },
            ) {
                composable(QingRoute.ONBOARDING) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val viewModel = remember {
                            PermissionOnboardingViewModel(
                                initialSnapshot = MediaPermissionChecker.readSnapshot(context),
                            )
                        }
                        PermissionOnboardingScreen(
                            viewModel = viewModel,
                            onNavigateToGallery = {
                                if (navController.currentDestination?.route == QingRoute.ONBOARDING) {
                                    navController.navigate(QingRoute.MAIN) {
                                        popUpTo(QingRoute.ONBOARDING) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            },
                        )
                    }
                }

                composable(QingRoute.MAIN) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val photosViewModel = remember {
                            PhotosViewModel(
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                customAlbumRepository = appContainer.customAlbumRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                vaultMoveCoordinator = vaultMoveCoordinator,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        val collectionsViewModel = remember {
                            CollectionsViewModel(
                                mediaRepository = appContainer.mediaRepository,
                                customAlbumRepository = appContainer.customAlbumRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        val searchViewModel = remember {
                            SearchViewModel(
                                mediaRepository = appContainer.mediaRepository,
                                aiRepository = appContainer.aiRepository,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        QingMainShell(
                            photosViewModel = photosViewModel,
                            collectionsViewModel = collectionsViewModel,
                            searchViewModel = searchViewModel,
                            onOpenMediaViewer = { mediaId, scope ->
                                navController.navigate(QingRoute.viewer(mediaId, scope))
                            },
                            onOpenQuickCollection = { type ->
                                val title = resources.getString(quickCollectionTitleRes(type))
                                navController.navigate(
                                    QingRoute.collectionDetail(
                                        target = CollectionTarget.fromQuickType(type),
                                        bucketId = -1L,
                                        title = title,
                                    ),
                                )
                            },
                            onOpenAlbumBucket = { bucket ->
                                navController.navigate(
                                    QingRoute.collectionDetail(
                                        target = CollectionTarget.BUCKET,
                                        bucketId = bucket.bucketId,
                                        title = bucket.bucketName,
                                    ),
                                )
                            },
                            onOpenCustomAlbum = { album ->
                                navController.navigate(
                                    QingRoute.collectionDetail(
                                        target = CollectionTarget.CUSTOM_ALBUM,
                                        bucketId = album.id,
                                        title = album.name,
                                    ),
                                )
                            },
                            onOpenLockedVault = {
                                navController.navigate(QingRoute.LOCKED_VAULT)
                            },
                            onOpenPlacesMap = {
                                navController.navigate(QingRoute.PLACES_MAP)
                            },
                            onOpenPeopleDirectory = {
                                navController.navigate(QingToolboxRoute.PEOPLE_DIRECTORY)
                            },
                            onOpenPersonDetail = { clusterId ->
                                navController.navigate(QingToolboxRoute.personDetail(clusterId))
                            },
                            onOpenImageEditor = { mediaId ->
                                navController.navigate(QingToolboxRoute.imageEditor(mediaId))
                            },
                            onOpenVideoEditor = { mediaId ->
                                navController.navigate(QingToolboxRoute.videoEditor(mediaId))
                            },
                            onOpenCollage = { ids ->
                                navController.navigate(QingToolboxRoute.collage(ids))
                            },
                            onOpenLongStitch = { ids ->
                                navController.navigate(QingToolboxRoute.stitch(ids))
                            },
                            onOpenCleaner = {
                                navController.navigate(QingToolboxRoute.DUPLICATE_CLEANER)
                            },
                            onOpenSettings = {
                                navController.navigate(QingRoute.SETTINGS)
                            },
                        )
                    }
                }

                composable(
                    route = QingRoute.DETAIL_PATTERN,
                    arguments = listOf(
                        navArgument(QingRoute.DETAIL_ARG_TARGET) { type = NavType.StringType },
                        navArgument(QingRoute.DETAIL_ARG_BUCKET) { type = NavType.LongType },
                        navArgument(QingRoute.DETAIL_ARG_TITLE) {
                            type = NavType.StringType
                            defaultValue = ""
                        },
                    ),
                ) { entry ->
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val targetName = entry.arguments?.getString(QingRoute.DETAIL_ARG_TARGET)
                            ?: CollectionTarget.BUCKET.name
                        val target = CollectionTarget.entries.firstOrNull { it.name == targetName }
                            ?: CollectionTarget.BUCKET
                        val bucketId = entry.arguments?.getLong(QingRoute.DETAIL_ARG_BUCKET) ?: -1L
                        val title = entry.arguments?.getString(QingRoute.DETAIL_ARG_TITLE).orEmpty()
                        val viewerScope = when (target) {
                            CollectionTarget.BUCKET -> "bucket_$bucketId"
                            CollectionTarget.CUSTOM_ALBUM -> "custom_$bucketId"
                            else -> target.name
                        }
                        val detailViewModel = remember(target, bucketId) {
                            AlbumDetailViewModel(
                                target = target,
                                bucketId = bucketId,
                                initialTitle = title,
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                customAlbumRepository = appContainer.customAlbumRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                vaultMoveCoordinator = vaultMoveCoordinator,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        AlbumDetailScreen(
                            viewModel = detailViewModel,
                            onNavigateBack = { navController.popBackStack() },
                            onOpenViewer = { mediaId ->
                                navController.navigate(QingRoute.viewer(mediaId, viewerScope))
                            },
                            isDocumentsCollection = target == CollectionTarget.QUICK_DOCUMENTS,
                            aiRepository = appContainer.aiRepository,
                            mediaRepository = appContainer.mediaRepository,
                        )
                    }
                }

                composable(
                    route = QingRoute.VIEWER_PATTERN,
                    arguments = listOf(
                        navArgument(QingRoute.VIEWER_ARG_ID) { type = NavType.LongType },
                        navArgument(QingRoute.VIEWER_ARG_SCOPE) {
                            type = NavType.StringType
                            defaultValue = "timeline"
                        },
                    ),
                ) { backStackEntry ->
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val mediaId = backStackEntry.arguments?.getLong(QingRoute.VIEWER_ARG_ID) ?: -1L
                        val scope = backStackEntry.arguments?.getString(QingRoute.VIEWER_ARG_SCOPE) ?: "timeline"
                        val viewerViewModel = remember(mediaId, scope) {
                            MediaViewerViewModel(
                                initialMediaId = mediaId,
                                sourceScope = scope,
                                appContext = context.applicationContext,
                                mediaRepository = appContainer.mediaRepository,
                                customAlbumRepository = appContainer.customAlbumRepository,
                                preferencesRepository = appContainer.preferencesRepository,
                                exifResolver = appContainer.exifResolver,
                                motionPhotoExtractor = appContainer.motionPhotoExtractor,
                                vaultMoveCoordinator = vaultMoveCoordinator,
                                dispatchers = appContainer.dispatchers,
                            )
                        }
                        MediaViewerScreen(
                            viewModel = viewerViewModel,
                            onNavigateBack = { navController.popBackStack() },
                            onEditMedia = { targetId, mediaType ->
                                if (mediaType == MediaType.VIDEO) {
                                    navController.navigate(QingToolboxRoute.videoEditor(targetId))
                                } else {
                                    navController.navigate(QingToolboxRoute.imageEditor(targetId))
                                }
                            },
                            aiRepository = appContainer.aiRepository,
                        )
                    }
                }

                composable(QingRoute.SETTINGS) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val settingsViewModel = remember {
                            SettingsViewModel(
                                appContext = context.applicationContext,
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
                        )
                    }
                }

                composable(QingRoute.LOCKED_VAULT) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val vaultViewModel = remember {
                            LockedVaultViewModel(
                                appContext = context.applicationContext,
                                vaultRepository = appContainer.lockedVaultRepository,
                                mediaRepository = appContainer.mediaRepository,
                                securityStore = appContainer.securityPreferencesStore,
                                appLockManager = appContainer.appLockManager,
                            )
                        }
                        LockedVaultScreen(
                            viewModel = vaultViewModel,
                            vaultRepository = appContainer.lockedVaultRepository,
                            keyProvider = appContainer.keystoreVaultKeyProvider,
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }
                }

                composable(QingRoute.PLACES_MAP) {
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        val placesFallback = resources.getString(R.string.map_unknown_city)
                        val placesViewModel = remember {
                            PlacesMapViewModel(
                                appContext = context.applicationContext,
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

                addCreationToolboxRoutes(navController = navController, appContainer = appContainer)
            }
        }
    }
}
