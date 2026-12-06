package io.github.wg2038.qinggallery.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.wg2038.qinggallery.BuildConfig
import io.github.wg2038.qinggallery.domain.usecase.MapPhotoCluster
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import kotlin.math.roundToInt

@Composable
fun OsmdroidFootprintMap(
    clusters: List<MapPhotoCluster>,
    layerStyle: MapTileLayerStyle,
    onlineTilesEnabled: Boolean,
    focusCoordinates: Pair<Double, Double>?,
    onZoomChanged: (Double) -> Unit,
    onClusterClick: (MapPhotoCluster) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val primaryColor = MaterialTheme.colorScheme.primary.toArgb()
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary.toArgb()
    val outlineColor = MaterialTheme.colorScheme.surface.toArgb()

    val mapView = remember {
        configureOsmdroidCache(context)
        MapView(context).apply {
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = false
            tilesScaleFactor = 1.0f
            setTileSource(HiDpiStandardTileSource)
            minZoomLevel = 2.0
            maxZoomLevel = 18.5
            controller.setZoom(4.2)
            controller.setCenter(GeoPoint(34.0, 108.0))
        }
    }

    var framedInitialClusters by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, mapView) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean = false
            override fun onZoom(event: ZoomEvent?): Boolean {
                onZoomChanged(mapView.zoomLevelDouble)
                return false
            }
        }
        mapView.addMapListener(listener)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onResume()

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.removeMapListener(listener)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(focusCoordinates) {
        val target = focusCoordinates ?: return@LaunchedEffect
        mapView.controller.animateTo(GeoPoint(target.first, target.second), 11.5, 450L)
    }

    LaunchedEffect(clusters) {
        if (!framedInitialClusters && clusters.isNotEmpty() && focusCoordinates == null) {
            framedInitialClusters = true
            if (clusters.size == 1) {
                val single = clusters.first()
                mapView.controller.setCenter(GeoPoint(single.centerLat, single.centerLon))
                mapView.controller.setZoom(10.5)
            } else {
                val points = clusters.map { GeoPoint(it.centerLat, it.centerLon) }
                val box = runCatching { BoundingBox.fromGeoPoints(points) }.getOrNull()
                if (box != null) {
                    mapView.post {
                        runCatching { mapView.zoomToBoundingBox(box, true, 96) }
                    }
                }
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val targetTileSource = resolveFootprintTileSource(layerStyle)
            val targetScaledToDpi = shouldScaleTilesToDpi(targetTileSource)
            if (view.isTilesScaledToDpi != targetScaledToDpi) {
                view.isTilesScaledToDpi = targetScaledToDpi
            }
            if (view.tilesScaleFactor != 1.0f) {
                view.tilesScaleFactor = 1.0f
            }
            if (view.tileProvider.tileSource.name() != targetTileSource.name()) {
                view.setTileSource(targetTileSource)
            }
            view.setUseDataConnection(onlineTilesEnabled)
            view.overlayManager.tilesOverlay.setColorFilter(
                if (layerStyle == MapTileLayerStyle.DARK) DARK_TILE_COLOR_FILTER else null,
            )

            val renderSignature = Triple(clusters, primaryColor, outlineColor)
            if (view.tag != renderSignature) {
                view.tag = renderSignature
                view.overlays.removeAll { it is Marker }
                val density = view.resources.displayMetrics.density
                for (cluster in clusters) {
                    val marker = Marker(view).apply {
                        position = GeoPoint(cluster.centerLat, cluster.centerLon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = cluster.label
                        icon = createClusterMarkerDrawable(
                            context = view.context,
                            count = cluster.items.size,
                            density = density,
                            fillColor = primaryColor,
                            textColor = onPrimaryColor,
                            borderColor = outlineColor,
                        )
                        setOnMarkerClickListener { _, _ ->
                            onClusterClick(cluster)
                            true
                        }
                    }
                    view.overlays.add(marker)
                }
                view.invalidate()
            }
        },
    )
}

private fun configureOsmdroidCache(context: Context) {
    val config = Configuration.getInstance()
    config.userAgentValue = "QingGallery/${BuildConfig.VERSION_NAME} (${context.packageName})"
    val basePath = File(context.cacheDir, "osmdroid")
    val tileCache = File(basePath, "tiles")
    basePath.mkdirs()
    tileCache.mkdirs()
    config.osmdroidBasePath = basePath
    config.osmdroidTileCache = tileCache
}

internal val HiDpiStandardTileSource: OnlineTileSourceBase = XYTileSource(
    "WikimediaIntl2x",
    0,
    19,
    512,
    "@2x.png",
    arrayOf("https://maps.wikimedia.org/osm-intl/"),
    "Wikimedia maps | © OpenStreetMap contributors",
    TileSourcePolicy(
        2,
        TileSourcePolicy.FLAG_NO_BULK or
            TileSourcePolicy.FLAG_NO_PREVENTIVE or
            TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL,
    ),
)

internal fun resolveFootprintTileSource(layerStyle: MapTileLayerStyle): OnlineTileSourceBase =
    when (layerStyle) {
        MapTileLayerStyle.STANDARD,
        MapTileLayerStyle.DARK,
        -> HiDpiStandardTileSource
        MapTileLayerStyle.TOPO -> TileSourceFactory.OpenTopo
    }

internal fun shouldScaleTilesToDpi(tileSource: OnlineTileSourceBase): Boolean =
    tileSource.tileSizePixels < 512

private fun createClusterMarkerDrawable(
    context: Context,
    count: Int,
    density: Float,
    fillColor: Int,
    textColor: Int,
    borderColor: Int,
): BitmapDrawable {
    val label = if (count > 999) "999+" else count.toString()
    val diameter = ((if (count >= 100) 40f else if (count >= 10) 34f else 28f) * density).roundToInt()
    val padding = (4f * density).roundToInt()
    val size = diameter + padding * 2
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    val radius = diameter / 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor
        style = Paint.Style.FILL
        setShadowLayer(2f * density, 0f, 1.5f * density, Color.argb(90, 0, 0, 0))
    }
    canvas.drawCircle(center, center, radius + 2f * density, borderPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = Paint.Style.FILL
    }
    canvas.drawCircle(center, center, radius, fillPaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = (if (label.length >= 3) 11f else 12.5f) * density
    }
    val textY = center - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(label, center, textY, textPaint)

    return BitmapDrawable(context.resources, bitmap)
}

private val DARK_TILE_COLOR_FILTER = ColorMatrixColorFilter(
    floatArrayOf(
        -0.88f, 0f, 0f, 0f, 232f,
        0f, -0.88f, 0f, 0f, 234f,
        0f, 0f, -0.82f, 0f, 240f,
        0f, 0f, 0f, 1f, 0f,
    ),
)
