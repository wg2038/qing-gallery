package io.github.wg2038.qinggallery.ui.map

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wg2038.qinggallery.R
import io.github.wg2038.qinggallery.core.designsystem.icon.QingIcons
import io.github.wg2038.qinggallery.core.designsystem.theme.QingShapeTokens
import io.github.wg2038.qinggallery.core.designsystem.theme.emphasized
import io.github.wg2038.qinggallery.data.worker.ReverseGeocodeWorker
import io.github.wg2038.qinggallery.ui.viewer.LocalViewerBoundsRegistry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesMapScreen(
    viewModel: PlacesMapViewModel,
    onNavigateBack: () -> Unit,
    onOpenMediaViewer: (Long) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showLayerMenu by remember { mutableStateOf(false) }

    val mediaLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.onIntent(PlacesMapIntent.RefreshLocationPermission)
    }

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is PlacesMapEffect.NavigateToViewer -> onOpenMediaViewer(effect.mediaId)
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
                            style = MaterialTheme.typography.labelMedium,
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
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = QingIcons.Refresh,
                                contentDescription = stringResource(R.string.map_rescan_locations),
                            )
                        }
                    }

                    Box {
                        IconButton(onClick = { showLayerMenu = true }) {
                            Icon(
                                imageVector = QingIcons.Globe,
                                contentDescription = stringResource(R.string.map_layers_menu),
                            )
                        }
                        DropdownMenu(
                            expanded = showLayerMenu,
                            onDismissRequest = { showLayerMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.map_online_tiles_toggle)) },
                                trailingIcon = {
                                    Switch(
                                        checked = uiState.onlineTilesEnabled,
                                        onCheckedChange = {
                                            viewModel.onIntent(PlacesMapIntent.SetOnlineTilesEnabled(it))
                                        },
                                    )
                                },
                                onClick = {
                                    viewModel.onIntent(
                                        PlacesMapIntent.SetOnlineTilesEnabled(!uiState.onlineTilesEnabled),
                                    )
                                },
                            )
                            MapTileLayerStyle.entries.forEach { style ->
                                val labelRes = when (style) {
                                    MapTileLayerStyle.STANDARD -> R.string.map_layer_standard
                                    MapTileLayerStyle.TOPO -> R.string.map_layer_topo
                                    MapTileLayerStyle.DARK -> R.string.map_layer_dark
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(labelRes)) },
                                    trailingIcon = if (uiState.layerStyle == style) {
                                        { Icon(QingIcons.Check, contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        viewModel.onIntent(PlacesMapIntent.SelectLayerStyle(style))
                                        showLayerMenu = false
                                    },
                                )
                            }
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
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                    val modes = PlacesViewMode.entries
                    modes.forEachIndexed { index, mode ->
                        val titleRes = when (mode) {
                            PlacesViewMode.MAP -> R.string.map_mode_map
                            PlacesViewMode.LIST -> R.string.map_mode_places
                        }
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            selected = uiState.viewMode == mode,
                            onClick = { viewModel.onIntent(PlacesMapIntent.SelectViewMode(mode)) },
                            icon = {
                                Icon(
                                    imageVector = if (mode == PlacesViewMode.MAP) QingIcons.Map else QingIcons.Location,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { Text(stringResource(titleRes), maxLines = 1) },
                        )
                    }
                }

                if (uiState.viewMode == PlacesViewMode.MAP && !uiState.onlineTilesEnabled) {
                    FilterChip(
                        selected = true,
                        onClick = { viewModel.onIntent(PlacesMapIntent.SetOnlineTilesEnabled(true)) },
                        label = { Text(stringResource(R.string.map_offline_badge), maxLines = 1) },
                    )
                }
            }

            if (!uiState.hasMediaLocationPermission) {
                MediaLocationPermissionBanner(
                    onGrantClick = {
                        mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f),
            ) {
                when {
                    uiState.viewMode == PlacesViewMode.LIST && uiState.cityPlaces.isEmpty() -> {
                        PlacesEmptyState(
                            onRescanClick = {
                                viewModel.onIntent(PlacesMapIntent.TriggerLocationScan(resetMissing = true))
                            },
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    uiState.viewMode == PlacesViewMode.LIST -> {
                        CityPlacesListView(
                            groups = uiState.cityPlaces,
                            onGroupClick = { viewModel.onIntent(PlacesMapIntent.OpenCityGroup(it)) },
                        )
                    }
                    else -> {
                        val focusCoords = uiState.activePreview?.let { preview ->
                            if (preview.centerLat != null && preview.centerLon != null) {
                                preview.centerLat to preview.centerLon
                            } else {
                                null
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .clip(QingShapeTokens.HeroMemoryCard),
                        ) {
                            OsmdroidFootprintMap(
                                clusters = uiState.clusters,
                                layerStyle = uiState.layerStyle,
                                onlineTilesEnabled = uiState.onlineTilesEnabled,
                                focusCoordinates = focusCoords,
                                onZoomChanged = { zoom -> viewModel.onIntent(PlacesMapIntent.UpdateZoom(zoom)) },
                                onClusterClick = { cluster -> viewModel.onIntent(PlacesMapIntent.OpenCluster(cluster)) },
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (uiState.clusters.isEmpty()) {
                                Surface(
                                    shape = QingShapeTokens.FloatingNavBar,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(16.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.map_no_gps_pins_hint),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val activePreview = uiState.activePreview
    val isViewerActive = LocalViewerBoundsRegistry.current?.isViewerActive == true
    if (activePreview != null && !isViewerActive) {
        PlacePreviewBottomSheet(
            preview = activePreview,
            onDismiss = { viewModel.onIntent(PlacesMapIntent.DismissPreview) },
            onMediaClick = { mediaId -> viewModel.onIntent(PlacesMapIntent.OpenMediaViewer(mediaId)) },
        )
    }
}

@Composable
private fun PlacesEmptyState(
    onRescanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.padding(32.dp),
    ) {
        Surface(
            shape = QingShapeTokens.AlbumCard,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Icon(
                imageVector = QingIcons.Map,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(18.dp).size(36.dp),
            )
        }
        Text(
            text = stringResource(R.string.map_empty_title),
            style = MaterialTheme.typography.titleMedium.emphasized(),
        )
        Text(
            text = stringResource(R.string.map_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilterChip(
            selected = false,
            onClick = onRescanClick,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(QingIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.map_rescan_locations))
                }
            },
        )
    }
}
