@file:kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.wg2038.qinggallery.ui.map

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.component.QingMorphingIndicator
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.core.designsystem.theme.tabularNumbers
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker

private const val INSTANT_DENIAL_THRESHOLD_MS = 250L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesMapScreen(
    viewModel: PlacesMapViewModel,
    onNavigateBack: () -> Unit,
    onOpenCityMedia: (placeKey: String, cityTitle: String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layoutDirection = LocalLayoutDirection.current

    var isMediaLocationPermanentlyDenied by rememberSaveable { mutableStateOf(false) }
    var lastPermissionRequestElapsedMs by remember { mutableLongStateOf(0L) }

    val openAppSettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    val mediaLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            isMediaLocationPermanentlyDenied = false
        } else {
            val activity = context.findActivity()
            val canShowRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_MEDIA_LOCATION,
            )
            if (!canShowRationale) {
                isMediaLocationPermanentlyDenied = true
                // If Android returned false immediately without showing a dialog (already
                // permanently denied in a prior session), route directly to App Settings so the
                // first tap is actionable instead of appearing dead.
                val elapsedMs = SystemClock.elapsedRealtime() - lastPermissionRequestElapsedMs
                if (lastPermissionRequestElapsedMs > 0L && elapsedMs < INSTANT_DENIAL_THRESHOLD_MS) {
                    openAppSettings()
                }
            }
        }
        viewModel.onIntent(PlacesMapIntent.RefreshLocationPermission)
    }

    LaunchedEffect(uiState.hasMediaLocationPermission) {
        if (uiState.hasMediaLocationPermission) {
            isMediaLocationPermanentlyDenied = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onIntent(PlacesMapIntent.RefreshLocationPermission)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PlacesMapEffect.NavigateToCityMedia -> {
                    onOpenCityMedia(effect.placeKey, effect.cityTitle)
                }

                is PlacesMapEffect.ScheduleLocationScan -> {
                    ReverseGeocodeWorker.enqueueIncremental(
                        context = context.applicationContext,
                        resetMissingGps = effect.resetMissing,
                    )
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.map_places_title),
                            style = MaterialTheme.typography.titleLarge.emphasized(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = pluralStringResource(
                                R.plurals.map_geotagged_summary,
                                uiState.totalGeotaggedCount,
                                uiState.totalGeotaggedCount,
                                uiState.cityPlaces.size,
                            ),
                            style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = QingIcons.Back,
                            contentDescription = stringResource(R.string.viewer_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !uiState.isScanning,
                        onClick = { viewModel.onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true)) },
                    ) {
                        if (uiState.isScanning) {
                            QingMorphingIndicator(
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Icon(
                                imageVector = QingIcons.Refresh,
                                contentDescription = stringResource(R.string.map_rescan_locations),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding(),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                ),
        ) {
            if (!uiState.hasMediaLocationPermission) {
                MediaLocationPermissionBanner(
                    onGrantClick = {
                        if (isMediaLocationPermanentlyDenied) {
                            openAppSettings()
                        } else {
                            lastPermissionRequestElapsedMs = SystemClock.elapsedRealtime()
                            mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
            ) {
                if (uiState.cityPlaces.isEmpty()) {
                    PlacesEmptyState(
                        isScanning = uiState.isScanning,
                        onRescanClick = {
                            viewModel.onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
                        },
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    CityPlacesListView(
                        groups = uiState.cityPlaces,
                        onGroupClick = { viewModel.onIntent(PlacesMapIntent.OpenCityGroup(it)) },
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun PlacesEmptyState(
    isScanning: Boolean,
    onRescanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.padding(32.dp),
    ) {
        Surface(
            shape = QingShapeTokens.AlbumCard,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Icon(
                imageVector = QingIcons.Location,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(18.dp)
                    .size(36.dp),
            )
        }
        Text(
            text = stringResource(R.string.map_empty_title),
            style = MaterialTheme.typography.titleMedium.emphasized(),
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.map_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(
            enabled = !isScanning,
            onClick = onRescanClick,
            shape = QingShapeTokens.Pill,
        ) {
            if (isScanning) {
                QingMorphingIndicator(
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Icon(QingIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.map_rescan_locations))
        }
    }
}
