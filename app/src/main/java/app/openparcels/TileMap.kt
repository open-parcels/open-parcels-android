package app.openparcels

import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedVisibility
import androidx.core.content.edit
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.Job
import coil3.network.HttpException
import coil3.request.ImageRequest
import coil3.size.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.key
import kotlin.math.pow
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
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

/**
 * "Recenter on every update" (the web's layer menu has the same): off, a map follows new places
 * until the user pans or zooms it; on, every update fits it to all places again. Kept per device.
 */
object MapPrefs {
    private const val KEY = "map_recenter"
    private const val BASE = "map_base"
    private const val OVERLAY = "map_overlay"

    /** "No overlay" picked on purpose, as opposed to none picked yet (the server's default). */
    const val NO_OVERLAY = "none"
    private val recenterState = kotlinx.coroutines.flow.MutableStateFlow(false)
    val recenter: kotlinx.coroutines.flow.StateFlow<Boolean> = recenterState
    private val baseState = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The base style picked on this device, as the web keeps it per browser; null: the server's. */
    val base: kotlinx.coroutines.flow.StateFlow<String?> = baseState
    private val overlayState = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The overlay picked, [NO_OVERLAY], or null for the server's default. */
    val overlay: kotlinx.coroutines.flow.StateFlow<String?> = overlayState

    fun load(context: android.content.Context) {
        val p = App.prefs(context)
        recenterState.value = p.getBoolean(KEY, false)
        baseState.value = p.getString(BASE, null)
        overlayState.value = p.getString(OVERLAY, null)
    }

    fun setRecenter(context: android.content.Context, on: Boolean) {
        App.prefs(context).edit { putBoolean(KEY, on) }
        recenterState.value = on
    }

    fun setBase(context: android.content.Context, id: String) {
        App.prefs(context).edit { putString(BASE, id) }
        baseState.value = id
    }

    fun setOverlay(context: android.content.Context, id: String?) {
        val value = id ?: NO_OVERLAY
        App.prefs(context).edit { putString(OVERLAY, value) }
        overlayState.value = value
    }
}

/** The base and overlay a map shows: this device's pick, else the server's defaults. */
@Composable
fun chosenStyle(layers: MapLayers?): Pair<MapLayer?, MapLayer?> {
    val baseId by MapPrefs.base.collectAsState()
    val overlayId by MapPrefs.overlay.collectAsState()
    val all = layers?.layers.orEmpty()
    val bases = all.filter { it.kind == "base" }
    val base = bases.firstOrNull { it.id == baseId } ?: bases.firstOrNull { it.id == layers?.defaultBase } ?: bases.firstOrNull()
    val overlays = all.filter { it.kind == "overlay" }
    val overlay = when (overlayId) {
        MapPrefs.NO_OVERLAY -> null
        null -> overlays.firstOrNull { it.id == layers?.defaultOverlay }
        else -> overlays.firstOrNull { it.id == overlayId }
    }
    return base to overlay
}

data class MapMarker(
    val lat: Double,
    val lon: Double,
    val color: Color,
    val icon: ImageVector? = null,
    val label: String? = null,
    /** A small dot of the way travelled rather than a pin. */
    val dot: Boolean = false,
    /** Shown in a card on the map when tapped ("5 min ago · 32 km/h · 1.4 km away"). */
    val info: String? = null,
    // Last, so a trailing lambda is the tap.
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
    /** An overlay (borders and labels) drawn over the base: its tile URL and deepest level. */
    overlay: Pair<String, Int>? = null,
) {
    var full by rememberSaveable { mutableStateOf(false) }
    val map = @Composable { mod: Modifier -> MapView(tileBase, markers, mod, route, maxZoom, attribution, overlay) }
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

/**
 * How far past the tiles' own deepest level the map still zooms in (the tiles drawn larger).
 * One level (2x): at 4x, the coarser tiles underneath grow past what a tablet's GPU draws in one
 * piece and the map showed holes.
 */
private const val OVERZOOM = 1

/** The largest a tile is drawn, in pixels; a coarser layer beyond it is left out. */
private const val MAX_TILE_PX = 2048.0

/** One step of the zoom buttons: half a level, finer than the tile levels. */
private const val ZOOM_STEP = 0.5

private val ZoomInIcon: ImageVector by lazy {
    ImageVector.Builder("ZoomIn", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 " +
                "5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14" +
                "C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14zM12,10h-2v2H9v-2H7V9h2V7h1v2h2v1z",
        ),
        fill = SolidColor(Color.Black),
    ).build()
}

@Composable
private fun MapView(
    tileBase: String?,
    markers: List<MapMarker>,
    modifier: Modifier,
    route: List<Pair<Double, Double>>,
    maxZoom: Int,
    attribution: String?,
    overlay: Pair<String, Int>?,
) {
    BoxWithConstraints(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        val density = LocalDensity.current
        val wPx = constraints.maxWidth.toDouble()
        val hPx = constraints.maxHeight.toDouble()
        val points = markers.map { it.lat to it.lon } + route
        val startZoom = remember(points, wPx) { fitZoom(points, wPx / density.density, hPx / density.density, maxZoom).toDouble() }
        val startLat = if (points.isEmpty()) 51.0 else (points.maxOf { it.first } + points.minOf { it.first }) / 2
        val startLon = if (points.isEmpty()) 10.0 else (points.maxOf { it.second } + points.minOf { it.second }) / 2
        // The deepest level the tile server really answers; starts at what the style says.
        var deepest by remember(tileBase, maxZoom) { mutableIntStateOf(maxZoom) }
        // The card of the tapped point, if any.
        var shown by remember { mutableStateOf<String?>(null) }
        // Never more than two levels past tiles that exist: further, they are drawn too large.
        val topZoom = (deepest + OVERZOOM).toDouble()
        // The pinch handler outlives compositions: it reads the limit through this.
        val currentTop by rememberUpdatedState(topZoom)
        var u by remember(points.isEmpty()) { mutableDoubleStateOf(worldX(startLon, 0)) }
        var v by remember(points.isEmpty()) { mutableDoubleStateOf(worldY(startLat, 0)) }
        var zoom by remember(points.isEmpty()) { mutableDoubleStateOf(startZoom) }
        // New places (a courier moving) refit the view until the user pans or zooms, or always
        // with "Recenter on every update"; as the web's maps do.
        var userMoved by remember { mutableStateOf(false) }
        val recenter by MapPrefs.recenter.collectAsState()
        LaunchedEffect(points) {
            if (points.isEmpty() || (userMoved && !recenter)) return@LaunchedEffect
            u = worldX(startLon, 0)
            v = worldY(startLat, 0)
            zoom = startZoom
        }
        LaunchedEffect(topZoom) { if (zoom > topZoom) zoom = topZoom }
        val scope = rememberCoroutineScope()
        var zoomJob by remember { mutableStateOf<Job?>(null) }
        fun zoomTo(target: Double) {
            zoomJob?.cancel()
            userMoved = true
            zoomJob = scope.launch {
                animate(zoom.toFloat(), target.coerceIn(1.0, topZoom).toFloat(), animationSpec = tween(250)) { value, _ -> zoom = value.toDouble() }
            }
        }
        val scale = density.density.toDouble()
        // Screen pixels per zoom-0 world pixel.
        val k = scale * 2.0.pow(zoom)
        fun sx(lon: Double) = ((worldX(lon, 0) - u) * k + wPx / 2).toFloat()
        fun sy(lat: Double) = ((worldY(lat, 0) - v) * k + hPx / 2).toFloat()

        Box(
            Modifier.fillMaxSize().pointerInput(wPx, hPx) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    zoomJob?.cancel()
                    userMoved = true
                    val before = scale * 2.0.pow(zoom)
                    // The point under the fingers stays under them while pinching.
                    // The point that was under the fingers (before this move) follows them.
                    val cu = u + (centroid.x - pan.x - wPx / 2) / before
                    val cv = v + (centroid.y - pan.y - hPx / 2) / before
                    zoom = (zoom + log2(gestureZoom.toDouble())).coerceIn(1.0, currentTop)
                    val after = scale * 2.0.pow(zoom)
                    u = cu - (centroid.x - wPx / 2) / after
                    v = (cv - (centroid.y - hPx / 2) / after).coerceIn(0.0, TILE)
                    u = ((u % TILE) + TILE) % TILE
                }
            },
        ) {
            if (tileBase != null) {
                // The level below is drawn first: while a tile loads, or where the deepest level
                // has none, the coarser one shows instead of an empty square.
                val level = floor(zoom).toInt().coerceIn(1, deepest)
                val tilePxAt = { z: Int -> k * TILE / (1 shl z) }
                for (z in listOf(level - 1, level).filter { it >= 1 && (it == level || tilePxAt(it) <= MAX_TILE_PX) }) {
                    TileLayer(tileBase, z, u, v, k, wPx, hPx) { refused ->
                        // A style that claims deeper tiles than its server gives: stop above them.
                        if (refused <= deepest && refused > 1) deepest = refused - 1
                    }
                }
                // The overlay on top, at its own deepest level, drawn larger one level past it like the
                // base; further in it is left out rather than blown up into blurred giant labels.
                overlay?.let { (overlayBase, overlayMax) ->
                    if (floor(zoom).toInt() <= overlayMax + OVERZOOM) {
                        TileLayer(overlayBase, floor(zoom).toInt().coerceIn(1, overlayMax), u, v, k, wPx, hPx) {}
                    }
                }
            }
            if (route.size > 1) {
                val color = LocalMapColors.current.route
                Canvas(Modifier.fillMaxSize()) {
                    val pts = route.map { (la, lo) -> Offset(sx(lo), sy(la)) }
                    for (i in 1 until pts.size) {
                        drawLine(color, pts[i - 1], pts[i], strokeWidth = 4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f)))
                    }
                }
            }
            // Dots first, so the pins lie on top of them.
            markers.sortedByDescending { it.dot }.forEach { m ->
                val px = sx(m.lon).roundToInt()
                val py = sy(m.lat).roundToInt()
                // A 30 dp pin (a 10 dp dot) inside a 48 dp touch target: the whole of it answers.
                val target = if (m.dot) 32.dp else 48.dp
                val half = with(density) { (target / 2).roundToPx() }
                val tap = m.onClick ?: m.info?.let { text -> { shown = text } }
                Box(
                    Modifier.offset { IntOffset(px - half, py - half) }.size(target)
                        .let { if (tap != null) it.clickable(onClickLabel = m.label) { tap() } else it },
                    contentAlignment = Alignment.Center,
                ) {
                    if (m.dot || m.icon == null) {
                        Box(Modifier.size(10.dp).background(m.color, CircleShape).border(1.dp, Color.White, CircleShape))
                    } else {
                        // The web's look: the outline icon in its colour over a soft shadow glow,
                        // no disc behind it.
                        Icon(
                            m.icon, null, tint = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier.size(28.dp).offset(y = 2.dp).blur(4.dp, BlurredEdgeTreatment.Unbounded),
                        )
                        Icon(m.icon, m.label, tint = m.color, modifier = Modifier.size(28.dp))
                    }
                }
            }
        }
        shown?.let { text ->
            // Top centre, clear of the zoom controls (left) and the corner rule (bottom right).
            Surface(
                shape = RoundedCornerShape(12.dp), tonalElevation = 3.dp, shadowElevation = 3.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp, start = 64.dp, end = 64.dp).clickable { shown = null },
            ) { Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) }
        }
        // Zoom controls top-left: the bottom-right corner may be covered by a floating window.
        var open by rememberSaveable { mutableStateOf(false) }
        Column(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val zoomText = stringResource(R.string.zoom_slider)
            FilledTonalIconToggleButton(open, { open = it }) { Icon(ZoomInIcon, zoomText) }
            AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.padding(top = 4.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton({ zoomTo(zoom + ZOOM_STEP) }) { Icon(Icons.Filled.Add, stringResource(R.string.zoom_in)) }
                        // A horizontal slider turned upright: top is closer.
                        Slider(
                            zoom.toFloat(), { zoomJob?.cancel(); userMoved = true; zoom = it.toDouble() },
                            valueRange = 1f..topZoom.toFloat(),
                            modifier = Modifier.semantics { contentDescription = zoomText }.upright().width(160.dp).height(40.dp),
                        )
                        val out = stringResource(R.string.zoom_out)
                        IconButton({ zoomTo(zoom - ZOOM_STEP) }, Modifier.semantics { contentDescription = out }) {
                            Text("–", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            FilledTonalIconButton({
                zoomJob?.cancel()
                u = worldX(startLon, 0); v = worldY(startLat, 0); zoomTo(startZoom)
                // "Show everything" hands the view back to the updates.
                userMoved = false
            }) { Icon(Icons.Filled.Home, stringResource(R.string.zoom_reset)) }
        }
        if (attribution != null) {
            Surface(color = Color.White.copy(alpha = 0.75f), modifier = Modifier.align(Alignment.BottomStart)) {
                Text(attribution, color = Color.Black, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
            }
        }
    }
}

/** A horizontal component laid out and drawn turned 90° counter-clockwise. */
private fun Modifier.upright(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth))
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(-(placeable.width - placeable.height) / 2, (placeable.width - placeable.height) / 2) { rotationZ = -90f }
    }
}

/** The answers that mean "this level has no such tile"; anything else may be tried again. */
private val REFUSALS = setOf(400, 403, 404)

/** A failed tile is asked again this many times, a little later each time. */
private const val TILE_RETRIES = 3

/**
 * One tile. A pinch asks for many at once, and a busy tile proxy turns some away (429, 5xx) or
 * the network drops one: those are asked again after a pause instead of leaving a hole. Only a
 * refusal ([REFUSALS]) means the level has no tiles here.
 */
@Composable
private fun TileImage(context: android.content.Context, url: String, modifier: Modifier, onRefused: () -> Unit) {
    var attempt by remember(url) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    key(attempt) {
        AsyncImage(
            // Decoded at the tile's own 256 px: zoomed far in, a tile is drawn thousands of
            // pixels wide, and decoding it at that size runs out of memory and shows nothing.
            model = ImageRequest.Builder(context).data(url).size(Size.ORIGINAL).build(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            onError = { state ->
                val code = (state.result.throwable as? HttpException)?.response?.code
                if (code in REFUSALS) {
                    onRefused()
                } else if (attempt < TILE_RETRIES) {
                    scope.launch {
                        delay(1_500L * (attempt + 1))
                        attempt++
                    }
                }
            },
            modifier = modifier,
        )
    }
}

/** The tiles of level [z] that cover the view, drawn [k] screen pixels per zoom-0 world pixel. */
@Composable
private fun TileLayer(tileBase: String, z: Int, u: Double, v: Double, k: Double, wPx: Double, hPx: Double, onRefused: (Int) -> Unit) {
    val n = 1 shl z
    val tilePx = k * TILE / n
    val left = u * n / TILE - wPx / 2 / tilePx
    val top = v * n / TILE - hPx / 2 / tilePx
    val density = LocalDensity.current
    val context = LocalContext.current
    val sizeDp = with(density) { (tilePx.toFloat() + 1f).toDp() }
    for (ty in max(0, floor(top).toInt())..min(n - 1, floor(top + hPx / tilePx).toInt())) {
        for (tx in floor(left).toInt()..floor(left + wPx / tilePx).toInt()) {
            val wrapped = ((tx % n) + n) % n
            val px = ((tx - left) * tilePx).roundToInt()
            val py = ((ty - top) * tilePx).roundToInt()
            TileImage(context, "$tileBase/$z/$wrapped/$ty", Modifier.offset { IntOffset(px, py) }.size(sizeDp)) { onRefused(z) }
        }
    }
}
