package app.openparcels

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

const val TILE = 256.0

/** Web Mercator: a point in world pixels at [zoom]. */
fun worldX(lon: Double, zoom: Int) = (lon + 180.0) / 360.0 * TILE * (1 shl zoom)

fun worldY(lat: Double, zoom: Int): Double {
    val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * TILE * (1 shl zoom)
}

fun lonOf(x: Double, zoom: Int) = x / (TILE * (1 shl zoom)) * 360.0 - 180.0

fun latOf(y: Double, zoom: Int): Double {
    val n = PI - 2.0 * PI * y / (TILE * (1 shl zoom))
    return Math.toDegrees(atan(sinh(n)))
}

/** The largest zoom (≤ [maxZoom]) at which all points fit in [widthPx]×[heightPx]. */
fun fitZoom(points: List<Pair<Double, Double>>, widthPx: Double, heightPx: Double, maxZoom: Int): Int {
    if (points.size < 2) return min(maxZoom, 13)
    val dx = worldX(points.maxOf { it.second }, 0) - worldX(points.minOf { it.second }, 0)
    val dy = worldY(points.minOf { it.first }, 0) - worldY(points.maxOf { it.first }, 0)
    val zx = if (dx <= 0) maxZoom.toDouble() else log2(widthPx * 0.8 / dx)
    val zy = if (dy <= 0) maxZoom.toDouble() else log2(heightPx * 0.8 / dy)
    return floor(min(zx, zy)).toInt().coerceIn(1, maxZoom)
}

data class MapMarker(
    val lat: Double,
    val lon: Double,
    val color: Color,
    val icon: ImageVector? = null,
    val label: String? = null,
    val onClick: (() -> Unit)? = null,
)

/**
 * A small slippy map drawn from the server's tile proxy (`/tiles/{layer}/{z}/{x}/{y}`), loaded
 * through Coil with the bearer header, so tiles once seen stay in the disk cache for offline use.
 */
@Composable
fun TileMap(
    tileBase: String?,
    markers: List<MapMarker>,
    modifier: Modifier = Modifier,
    route: List<Pair<Double, Double>> = emptyList(),
    maxZoom: Int = 18,
    attribution: String? = null,
) {
    var full by rememberSaveable { mutableStateOf(false) }
    val map = @Composable { mod: Modifier -> MapView(tileBase, markers, mod, route, maxZoom, attribution) }
    Box(modifier) {
        map(Modifier.fillMaxSize())
        // Top-right, like the zoom buttons kept out of the bottom-right corner (floating windows).
        FilledTonalIconButton({ full = true }, Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            Icon(FullscreenIcon, stringResource(R.string.map_fullscreen))
        }
    }
    if (full) {
        Dialog({ full = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            // The map keeps clear of the status and navigation bars, so no control sits under them.
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
                map(Modifier.fillMaxSize())
                FilledTonalIconButton({ full = false }, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(Icons.Filled.Close, stringResource(R.string.map_fullscreen_close)) }
            }
        }
    }
}

/** Material's "fullscreen" glyph (not in material-icons-core). */
private val FullscreenIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Fullscreen") {
        materialPath {
            moveTo(7f, 14f); horizontalLineTo(5f); verticalLineToRelative(5f); horizontalLineToRelative(5f)
            verticalLineToRelative(-2f); horizontalLineTo(7f); close()
            moveTo(5f, 10f); horizontalLineToRelative(2f); verticalLineTo(7f); horizontalLineToRelative(3f)
            verticalLineTo(5f); horizontalLineTo(5f); close()
            moveTo(17f, 17f); horizontalLineToRelative(-3f); verticalLineToRelative(2f); horizontalLineToRelative(5f)
            verticalLineToRelative(-5f); horizontalLineToRelative(-2f); close()
            moveTo(14f, 5f); verticalLineToRelative(2f); horizontalLineToRelative(3f); verticalLineToRelative(3f)
            horizontalLineToRelative(2f); verticalLineTo(5f); close()
        }
    }
}

@Composable
private fun MapView(
    tileBase: String?,
    markers: List<MapMarker>,
    modifier: Modifier,
    route: List<Pair<Double, Double>>,
    maxZoom: Int,
    attribution: String?,
) {
    BoxWithConstraints(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth.toDouble()
        val hPx = constraints.maxHeight.toDouble()
        val points = markers.map { it.lat to it.lon } + route
        val startZoom = remember(points, wPx) { fitZoom(points, wPx / density.density, hPx / density.density, maxZoom) }
        var zoom by remember(points) { mutableIntStateOf(startZoom) }
        val startLat = if (points.isEmpty()) 51.0 else (points.maxOf { it.first } + points.minOf { it.first }) / 2
        val startLon = if (points.isEmpty()) 10.0 else (points.maxOf { it.second } + points.minOf { it.second }) / 2
        var lat by remember(points) { mutableDoubleStateOf(startLat) }
        var lon by remember(points) { mutableDoubleStateOf(startLon) }
        // Tiles are drawn at 256 dp-ish: one tile pixel is one dp.
        val scale = density.density.toDouble()
        val cx = worldX(lon, zoom)
        val cy = worldY(lat, zoom)
        val left = cx - wPx / scale / 2
        val top = cy - hPx / scale / 2
        val n = 1 shl zoom

        Box(
            Modifier.fillMaxSize().pointerInput(zoom) {
                // The gesture reports small steps: collect them until they make a zoom level.
                var pinch = 1f
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    pinch *= gestureZoom
                    val x = worldX(lon, zoom) - pan.x / scale
                    val y = (worldY(lat, zoom) - pan.y / scale).coerceIn(0.0, TILE * n)
                    lon = lonOf(x, zoom).let { ((it + 540) % 360) - 180 }
                    lat = latOf(y, zoom)
                    if (pinch > 1.6f && zoom < maxZoom) {
                        pinch = 1f
                        zoom++
                    } else if (pinch < 0.6f && zoom > 1) {
                        pinch = 1f
                        zoom--
                    }
                }
            },
        ) {
            if (tileBase != null) {
                val x0 = floor(left / TILE).toInt()
                val y0 = floor(top / TILE).toInt()
                val x1 = floor((left + wPx / scale) / TILE).toInt()
                val y1 = floor((top + hPx / scale) / TILE).toInt()
                for (ty in max(0, y0)..min(n - 1, y1)) {
                    for (tx in x0..x1) {
                        val wrapped = ((tx % n) + n) % n
                        val px = ((tx * TILE - left) * scale).roundToInt()
                        val py = ((ty * TILE - top) * scale).roundToInt()
                        AsyncImage(
                            model = "$tileBase/$zoom/$wrapped/$ty",
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.offset { IntOffset(px, py) }.size((TILE).dp),
                        )
                    }
                }
            }
            if (route.size > 1) {
                val color = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize()) {
                    val pts = route.map { (la, lo) ->
                        Offset(((worldX(lo, zoom) - left) * scale).toFloat(), ((worldY(la, zoom) - top) * scale).toFloat())
                    }
                    for (i in 1 until pts.size) {
                        drawLine(color, pts[i - 1], pts[i], strokeWidth = 4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f)))
                    }
                }
            }
            markers.forEach { m ->
                val px = ((worldX(m.lon, zoom) - left) * scale).roundToInt()
                val py = ((worldY(m.lat, zoom) - top) * scale).roundToInt()
                // A 30 dp dot inside a 48 dp touch target.
                val target = 48.dp
                val half = with(density) { (target / 2).roundToPx() }
                Box(
                    Modifier.offset { IntOffset(px - half, py - half) }.size(target)
                        .let { if (m.onClick != null) it.clickable { m.onClick.invoke() } else it },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(30.dp).background(m.color, CircleShape).border(2.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (m.icon != null) Icon(m.icon, m.label, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        // Zoom buttons top-left: the bottom-right corner may be covered by a floating window.
        Column(Modifier.align(Alignment.TopStart).padding(8.dp)) {
            FilledTonalIconButton({ if (zoom < maxZoom) zoom++ }) { Icon(Icons.Filled.Add, stringResource(R.string.zoom_in)) }
            val out = stringResource(R.string.zoom_out)
            FilledTonalIconButton({ if (zoom > 1) zoom-- }, Modifier.semantics { contentDescription = out }) {
                Text("–", style = MaterialTheme.typography.titleLarge)
            }
            FilledTonalIconButton({ zoom = startZoom; lat = startLat; lon = startLon }) { Icon(Icons.Filled.Home, stringResource(R.string.zoom_reset)) }
        }
        if (attribution != null) {
            Surface(color = Color.White.copy(alpha = 0.75f), modifier = Modifier.align(Alignment.BottomStart)) {
                Text(attribution, color = Color.Black, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
            }
        }
    }
}
