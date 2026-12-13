package app.openparcels

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * One parcel as the web's detail page: header, delivery card, usual arrival, map, timeline,
 * items, connections and facts. In two panes the bar carries no title (the header shows it).
 */
/** A loaded database answer, so "not there" differs from "not read yet". */
class Loaded<T>(val value: T)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParcelDetail(app: App, requestedId: String, onBack: (() -> Unit)?, onOrder: (String) -> Unit, shared: SharedScope?) {
    // A parcel added offline gets its server id once sent: follow it.
    val swapped by remember(requestedId) { app.repo.swappedId(requestedId) }.collectAsStateWithLifecycle(null)
    val id = swapped ?: requestedId
    val row by remember(id) { app.db.dao().parcel(id).map { r -> Loaded(r) }.flowOn(Dispatchers.Default) }
        .collectAsStateWithLifecycle(null)
    val parcel = row?.value?.let { r -> runCatching { r.parcel() }.getOrNull() }
    var fetched by remember(id) { mutableStateOf(false) }
    // A detail that lost its timeline (changed by a sync or an edit) is fetched again while open.
    LaunchedEffect(id, row?.value?.full) {
        if (row?.value?.full != true) app.repo.refreshParcel(id)
        fetched = true
    }
    val pending by app.repo.pendingTargets.collectAsStateWithLifecycle(emptyList())
    val editable = remember { canEdit(app.tokens.current()) }
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        RenameDialog(parcel?.label, { renaming = false }) { label ->
            renaming = false
            app.repo.submit(Change.ParcelLabel(id, label))
        }
    }
    val edit: (Change) -> Unit = { c -> app.repo.submit(c) }
    var deleting by remember { mutableStateOf(false) }
    var statusing by remember { mutableStateOf(false) }
    if (deleting) ConfirmDialog(stringResource(R.string.w_parcels_confirmDelete), stringResource(R.string.w_orders_delete), { deleting = false }) {
        deleting = false
        edit(Change.DeleteParcel(id))
        onBack?.invoke()
    }
    if (statusing) parcel?.let { p ->
        StatusDialog(p, { statusing = false }) { status -> statusing = false; edit(Change.ParcelManualStatus(id, status)) }
    }
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            TopAppBar(
                title = { Text(stringResource(R.string.w_parcels_columnParcel)) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                windowInsets = WindowInsets(0),
            )
        }
        // The edit actions and the "check now" card, at the end of the page (or its left column).
        val actionItems: LazyListScope.(Parcel) -> Unit = { shown ->
            item(key = "actions") {
                ActionsCard(
                    editable,
                    listOf(
                        R.string.rename to { renaming = true },
                        (if (shown.archivedAt == null) R.string.archive else R.string.unarchive) to
                            { edit(Change.ParcelArchived(id, shown.archivedAt == null)) },
                        (if (shown.manualStatus == "delivered") R.string.w_parcels_markNotDelivered else R.string.w_parcels_markDelivered) to
                            { edit(Change.ParcelManualStatus(id, if (shown.manualStatus == "delivered") null else "delivered")) },
                        R.string.w_parcels_changeStatus to { statusing = true },
                        R.string.w_orders_delete to { deleting = true },
                    ),
                )
            }
            if (!isLocalId(id)) item(key = "check") { CheckCard(app, id) }
        }
        val p = parcel
        var allEvents by rememberSaveable(id) { mutableStateOf(false) }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            // Landscape tablets: two columns, the timeline alone on the right and everything else
            // on the left, each scrolling on its own.
            // Landscape only: in portrait the two columns squeeze the map and cards to half width.
            val wide = maxWidth >= SIDE_BY_SIDE_MIN && maxWidth > maxHeight
            if (p != null && wide) {
                Row(
                    Modifier.widthIn(max = 1400.dp).fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LazyColumn(
                        Modifier.weight(1.4f).fillMaxHeight(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        parcelContent(app, p, shared, onOrder, id in pending, wideMap = true)
                        actionItems(p)
                    }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        timelineItems(p)
                    }
                }
                return@BoxWithConstraints
            }
            LazyColumn(
                Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (p == null && row != null && fetched) {
                    item { Text(stringResource(R.string.not_found), style = MaterialTheme.typography.titleMedium) }
                } else if (p == null) {
                    item { Shimmer(Modifier.fillMaxWidth().height(160.dp)) }
                    items(4) { Shimmer(Modifier.fillMaxWidth().height(56.dp)) }
                } else {
                    // One column: the timeline last and folded, so a long history buries nothing.
                    parcelContent(app, p, shared, onOrder, id in pending, wideMap = false)
                    actionItems(p)
                    timelineItems(p, if (allEvents) null else TIMELINE_PREVIEW) { allEvents = true }
                }
            }
        }
    }
}

/** Detail panes at least this wide show two columns: everything, and the timeline on its own. */
private val SIDE_BY_SIDE_MIN = 700.dp

private fun LazyListScope.parcelContent(
    app: App, p: Parcel, shared: SharedScope?, onOrder: (String) -> Unit, pending: Boolean, wideMap: Boolean,
) {
    item(key = "head") { Header(app, p, shared, pending) }
    item(key = "eta") { EtaCard(app, p) }
    if (!p.delivered && p.prediction?.differs == true) item(key = "prediction") { PredictionCard(p.prediction) }
    item(key = "map") { ParcelMap(app, p, if (wideMap) 380.dp else 260.dp) }
    item(key = "items") { ItemsSection(p) }
    item(key = "sources") { SourcesSection(app, p) }
    item(key = "facts") { Facts(p, onOrder) }
}

/** Events shown before "Show more" in the one-column page, so a long history buries nothing. */
private const val TIMELINE_PREVIEW = 8

private fun LazyListScope.timelineItems(p: Parcel, limit: Int? = null, onShowAll: () -> Unit = {}) {
    item(key = "tl-h") { SectionTitle(stringResource(R.string.w_parcels_history)) }
    val all = timelineOf(p)
    val events = if (limit == null) all else all.take(limit)
    if (events.isEmpty()) {
        item(key = "tl-none") { Text(stringResource(R.string.w_parcels_noHistory), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } else {
        var lastDay: LocalDate? = null
        events.forEachIndexed { i, e ->
            val day = parseDay(e.at, ZoneId.systemDefault())
            if (day != null && day != lastDay) {
                lastDay = day
                item(key = "day-$i") { DayHeader(day) }
            }
            item(key = "ev-$i") { EventRow(e, newest = i == 0, last = i == events.size - 1) }
        }
        if (events.size < all.size) {
            item(key = "tl-more") {
                TextButton(onShowAll) { Text("${stringResource(R.string.w_common_loadMore)} (${all.size - events.size})") }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Header(app: App, p: Parcel, shared: SharedScope?, pending: Boolean) {
    val carriers = LocalCarriers.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ParcelPicture(app, p, Modifier.size(84.dp).sharedPicture(p.id, shared))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(carriers.name(p.carrier), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        p.title,
                        style = if (p.title.length > 60) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusChip(parcelLook(p.status))
                if (p.manualStatus != null) Text(stringResource(R.string.w_parcels_setByHand), style = MaterialTheme.typography.labelSmall)
                if (p.archivedAt != null) Text(stringResource(R.string.w_parcels_archived), style = MaterialTheme.typography.labelMedium)
                if (pending) PendingMarker()
            }
            Spacer(Modifier.height(14.dp))
            JourneyIndicator(p.status)
        }
    }
}

/** "Expected …" or "Delivery date …", with the delivery photo when the carrier kept one. */
@Composable
private fun EtaCard(app: App, p: Parcel) {
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val good = LocalStatusColors.current
    val colors = if (p.delivered) CardDefaults.cardColors(containerColor = good.good, contentColor = good.onGood) else CardDefaults.cardColors()
    Card(Modifier.fillMaxWidth(), colors = colors) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (p.delivered) Icons.Filled.Home else Icons.Filled.DateRange, null)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (p.delivered) R.string.w_parcels_deliveryDate else R.string.w_parcels_expectedDelivery),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    val stops = p.live?.stopsAway
                    // How far from home, as the web says it; the server works the distance out.
                    val away = p.location?.homeKm?.takeIf { !p.delivered }?.let { stringResource(R.string.w_parcels_away, formatDistance(it, locale)) }
                    val expected = expectedText(expectedOf(p.expectedDays, p.expectedFrom, p.expectedTo, LocalDate.now(zone), zone, locale))
                    val text = when {
                        p.delivered -> formatDateTime(p.deliveredAt, zone, locale) ?: "—"
                        stops != null -> listOfNotNull(stopsAway(stops), away).joinToString(" · ")
                        expected != null -> listOfNotNull(expected, away).joinToString(" · ")
                        away != null -> stringResource(R.string.w_parcels_pendingAway, away)
                        else -> stringResource(R.string.w_parcels_pending)
                    }
                    Text(text, style = MaterialTheme.typography.titleMedium)
                }
            }
            val photo = p.deliveryPhoto
            if (p.delivered && photo != null) {
                val url = app.api.absolute(photo)
                var viewing by remember { mutableStateOf(false) }
                if (viewing && url != null) PhotoViewer(url, stringResource(R.string.w_parcels_deliveryPhoto)) { viewing = false }
                Spacer(Modifier.height(12.dp))
                AsyncImage(
                    url, stringResource(R.string.w_parcels_deliveryPhoto),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(12.dp)).clickable { viewing = true },
                )
            }
        }
    }
}

@Composable
private fun PredictionCard(prediction: Prediction) {
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val step = prediction.step
    val stepText = step.text ?: step.stopsAway?.let { stopsAway(it) } ?: step.status?.let { parcelStatusLabel(it) }.orEmpty()
    val where = when {
        prediction.basis == "distance" && step.distanceKm != null ->
            stringResource(R.string.w_parcels_usuallyAway, formatDistance(step.distanceKm, locale))
        prediction.basis == "place" && step.location != null -> stringResource(R.string.w_parcels_usuallyIn, step.location)
        else -> ""
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Row(Modifier.padding(16.dp)) {
            Icon(Icons.Filled.Refresh, null)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(R.string.w_parcels_usuallyArrives), style = MaterialTheme.typography.labelMedium)
                Text(
                    formatWindow(prediction.from, prediction.to, zone, locale),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    pluralStringResource(
                        R.plurals.w_parcels_usuallyBasis, prediction.samples,
                        prediction.samples, formatDuration(prediction.usualMinutes), stepText, where,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** Where the parcel is: last place, live courier, its route and home, on the server's tiles. */
@Composable
private fun ParcelMap(app: App, p: Parcel, mapHeight: Dp = 260.dp) {
    val layersJson by app.repo.mapLayers.collectAsStateWithLifecycle(null)
    val settingsJson by app.repo.settings.collectAsStateWithLifecycle(null)
    val layers = remember(layersJson) { layersJson?.let { runCatching { ApiJson.decodeFromString(MapLayers.serializer(), it) }.getOrNull() } }
    val home = remember(settingsJson) { settingsJson?.let { runCatching { ApiJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull()?.home } }
    val c = MaterialTheme.colorScheme
    val locale = Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val awayText = stringResource(R.string.w_map_away, "%s")
    // "12:41 · 32 km/h · 1.4 km away", as the web's popups say it; the server worked out both.
    fun info(at: String?, speed: Int?, km: Double?): String = listOfNotNull(
        formatTime(at, zone, locale),
        speed?.let { formatSpeed(it, locale) },
        km?.let { awayText.replace("%s", formatDistance(it, locale)) },
    ).joinToString(" · ")
    val markers = buildList {
        val mapColors = LocalMapColors.current
        val route = mapColors.route
        p.courierTrack.forEach { add(MapMarker(it.latitude, it.longitude, route, dot = true, info = info(it.at, it.speedKmh, it.homeKm))) }
        p.history.forEach { e ->
            val lat = e.latitude ?: return@forEach
            val lon = e.longitude ?: return@forEach
            add(MapMarker(lat, lon, c.tertiary, dot = true, label = e.location, info = listOfNotNull(e.location, info(e.timestamp, e.speedKmh, e.homeKm)).joinToString(" · ")))
        }
        home?.let { add(MapMarker(it.latitude, it.longitude, mapColors.home, Lucide.House, stringResource(R.string.w_map_home))) }
        p.location?.let { add(MapMarker(it.latitude, it.longitude, mapColors.forTransport(p.transport), transportIcon(p.transport), it.name)) }
        val live = p.live
        if (live?.latitude != null && live.longitude != null && live.state != "ended") {
            add(
                MapMarker(
                    live.latitude, live.longitude, mapColors.courier, Lucide.Van, stringResource(R.string.w_map_courier),
                    info = info(p.location?.at, live.speedKmh, p.location?.homeKm),
                ),
            )
        }
    }
    if (markers.isEmpty() || layers == null) return
    // The style picked on the Live map applies here too, as on the web.
    val (base, overlay) = chosenStyle(layers)
    if (base == null) return
    TileMap(
        tileBase = app.api.tileBase(base.id),
        markers = markers,
        route = p.courierTrack.map { it.latitude to it.longitude },
        maxZoom = base.maxZoom,
        attribution = listOfNotNull(base.attribution, overlay?.attribution).joinToString(" · ") { plainText(it) },
        overlay = overlay?.let { app.api.tileBase(it.id)?.let { url -> url to it.maxZoom } },
        modifier = Modifier.fillMaxWidth().height(mapHeight).clip(RoundedCornerShape(16.dp)),
    )
}

@Composable
private fun DayHeader(day: LocalDate) {
    val text = java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(Locale.getDefault()).format(day)
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
}

/** The web's timeline: newest on top, server entries first, else the carrier's raw history. */
fun timelineOf(p: Parcel): List<TimelineEntry> {
    val entries = p.timeline.ifEmpty { p.history.map { TimelineEntry(it.timestamp, "tracking", null, it.status, it.rawStatus, it.location, provider = it.provider) } }
    return entries.sortedByDescending { it.at }
}

@Composable
private fun EventRow(e: TimelineEntry, newest: Boolean, last: Boolean) {
    val zone = ZoneId.systemDefault()
    val look = parcelLook(e.status ?: if (e.kind == "live" && e.value == "delivered") "delivered" else "unknown")
    val dotColor = when {
        e.status != null || newest -> look.content
        else -> MaterialTheme.colorScheme.outline
    }
    val dotBg = if (e.status != null || newest) look.container else MaterialTheme.colorScheme.surfaceVariant
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(32.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(if (newest) 28.dp else 22.dp).clip(CircleShape).background(dotBg),
                contentAlignment = Alignment.Center,
            ) { Icon(look.icon, null, tint = dotColor, modifier = Modifier.size(if (newest) 16.dp else 13.dp)) }
            if (!last) Box(Modifier.width(2.dp).weight(1f).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                timelineText(e).ifBlank { parcelStatusLabel(e.status ?: "unknown") },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (newest) FontWeight.SemiBold else FontWeight.Normal,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val chip = if (e.kind == "tracking") e.status?.let { parcelStatusLabel(it) } else timelineKindLabel(e.kind)
                if (chip != null) {
                    Text(
                        chip, style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                Text(formatTime(e.at, zone, Locale.getDefault()).orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // The source that reported the scan, as the web's `timeline-source` (decision record 0008).
                e.provider?.let { id ->
                    val name = LocalCarriers.current.name(id)
                    val reported = stringResource(R.string.w_parcels_reportedBy, name)
                    Text(
                        name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { contentDescription = reported },
                    )
                }
            }
            e.location?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        listOfNotNull(it, e.distanceKm?.let { km -> "+" + formatDistance(km, Locale.getDefault()) }).joinToString("  "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ItemsSection(p: Parcel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.w_parcels_items))
        if (p.items.isEmpty()) Text(stringResource(R.string.w_parcels_noItems), color = MaterialTheme.colorScheme.onSurfaceVariant)
        p.items.forEach { ItemRow(it, p.status) }
        val others = otherOrderItems(p)
        if (others.isNotEmpty()) {
            Text(stringResource(R.string.w_parcels_alsoInOrder), style = MaterialTheme.typography.labelLarge)
            others.forEach { item ->
                ItemRow(item, null)
                Text(
                    stringResource(if (item.parcelId == null) R.string.w_parcels_parcelNotKnown else R.string.w_parcels_inAnotherParcel),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 60.dp),
                )
            }
        }
    }
}

/** The order's other items, as the web's `otherOrderItems`. */
fun otherOrderItems(p: Parcel): List<Item> {
    val own = p.items.map { it.title }.toSet()
    return p.orders.flatMap { it.items }.filter { line -> if (line.parcelId == null) line.title !in own else line.parcelId != p.id }
}

/** What a tracking source last said, as the web's `answerText`. */
@Composable
private fun sourceAnswerText(c: ParcelConnection): String = stringResource(
    when {
        c.ignored -> R.string.w_parcels_sourceNotAsked
        c.answer == "found" -> R.string.w_parcels_sourceAnswers_found
        c.answer == "empty" -> R.string.w_parcels_sourceAnswers_empty
        c.answer == "not_found" -> R.string.w_parcels_sourceAnswers_not_found
        else -> R.string.w_parcels_sourceAnswers_pending
    },
)

/**
 * Every source of the parcel (decision record 0008), as the web's `Sources`: each tracking provider
 * that takes its number with a tick to stop or resume asking it about this parcel (online admins
 * only), and the inboxes, shops and accounts that report it.
 */
@Composable
private fun SourcesSection(app: App, p: Parcel) {
    val carriers = LocalCarriers.current
    var busy by remember { mutableStateOf(false) }
    var waitingNote by remember { mutableStateOf<String?>(null) }
    val writer = rememberWriter { busy = false }
    val zone = ZoneId.systemDefault()
    val waitingText = stringResource(R.string.w_parcels_askNowWaiting, "%1\$s", "%2\$s")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle(stringResource(R.string.w_parcels_sources))
        if (p.connections.isEmpty()) {
            Text(stringResource(R.string.w_parcels_noSources), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        if (p.connections.any { it.kind == "tracking" }) {
            Text(stringResource(R.string.w_parcels_sourcesHint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        WriteGuard(app) { enabled ->
            p.connections.forEach { c ->
                SourceRow(c, carriers, enabled && !busy && !isLocalId(p.id), onAsk = {
                    busy = true
                    waitingNote = null
                    writer.run {
                        try {
                            val r = app.api.write("POST", "api/v1/parcels/${p.id}/sources/${c.connectionId}/ask")
                            val until = (r as? kotlinx.serialization.json.JsonObject)?.get("deferred_until")
                                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                            waitingNote = until?.let { formatDateTime(it, zone, Locale.getDefault()) }
                                ?.let { waitingText.format(c.label, it) }
                            app.repo.refreshParcel(p.id)
                        } finally {
                            busy = false
                        }
                    }
                }) { ignored ->
                    busy = true
                    writer.run {
                        try {
                            app.api.write(
                                "PATCH", "api/v1/parcels/${p.id}/sources/${c.connectionId}",
                                """{"ignored":$ignored}""",
                            )
                            app.repo.refreshParcel(p.id)
                        } finally {
                            busy = false
                        }
                    }
                }
            }
        }
        waitingNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun SourceRow(
    c: ParcelConnection,
    carriers: CarrierBook,
    enabled: Boolean,
    onAsk: () -> Unit,
    onTick: (ignored: Boolean) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val facts = if (c.kind == "tracking") {
        sourceAnswerText(c)
    } else {
        connectionKindLabel(c.kind) + c.readBy?.let { ", " + stringResource(R.string.w_parcels_readBy) + " " + carriers.name(it) }.orEmpty()
    }
    val seen = formatDateTime(c.lastSeenAt, zone, Locale.getDefault())?.let { stringResource(R.string.w_parcels_seen, it) }.orEmpty()
    // When it asks next, as the web's `nextAskText`.
    val next = c.nextAskAt?.takeIf { c.kind == "tracking" && !c.ignored }
        ?.let { formatDateTime(it, zone, Locale.getDefault()) }
        ?.let { stringResource(R.string.w_parcels_sourceNextAsk, it) }.orEmpty()
    val ask = stringResource(R.string.w_parcels_askSource, c.label)
    val askNowTitle = stringResource(R.string.w_parcels_askNowTitle, c.label)
    Row(
        Modifier.fillMaxWidth().alpha(if (c.ignored) 0.6f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (c.kind == "tracking") {
            Checkbox(
                checked = !c.ignored,
                onCheckedChange = { onTick(!it) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = ask },
            )
        } else {
            Spacer(Modifier.width(48.dp))
        }
        CarrierTile(c.provider, Modifier.size(32.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                if (c.lead) {
                    val why = stringResource(R.string.w_parcels_sourceLeadsTitle)
                    Text(
                        stringResource(R.string.w_parcels_sourceLeads), style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 6.dp, vertical = 1.dp).semantics { contentDescription = why },
                    )
                }
            }
            Text("$facts$next$seen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (c.kind == "tracking" && !c.ignored) {
            androidx.compose.material3.TextButton(
                onAsk,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = askNowTitle },
            ) { Text(stringResource(R.string.w_parcels_askNow)) }
        }
    }
}

@Composable
private fun Facts(p: Parcel, onOrder: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val carriers = LocalCarriers.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.w_parcels_details), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.w_parcels_trackingNumber), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.trackingNumber, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                OutlinedButton({
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("tracking", p.trackingNumber)))
                        copied = true
                    }
                }) { Text(stringResource(if (copied) R.string.copied else R.string.copy)) }
            }
            Fact(stringResource(R.string.carrier), carriers.name(p.carrier))
            p.rawStatus?.let { Fact(stringResource(R.string.w_parcels_carrierSays), it) }
            Fact(stringResource(R.string.w_parcels_columnLookup), lookupPhrase(p.lookup.state))
            (p.pickupPoint ?: if (p.pickup) stringResource(R.string.w_common_yes) else null)?.let { Fact(stringResource(R.string.w_parcels_pickupPoint), it) }
            p.sender?.let { Fact(stringResource(R.string.w_parcels_sender), it) }
            Fact(
                stringResource(R.string.w_parcels_direction),
                stringResource(if (p.direction == "sending") R.string.w_parcels_sending else R.string.w_parcels_receiving),
            )
            if (p.orders.isNotEmpty()) {
                Column {
                    Text(pluralStringResource(R.plurals.w_parcels_orders, p.orders.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    p.orders.forEach { o ->
                        Text(
                            "${carriers.name(o.shop)} ${o.orderNumber}",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { onOrder(o.id) }.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            p.live?.speedKmh?.let { Fact(stringResource(R.string.w_parcels_courierSpeed), formatSpeed(it, Locale.getDefault())) }
            p.trip?.let { trip ->
                val locale = Locale.getDefault()
                Fact(
                    stringResource(R.string.w_parcels_trip),
                    stringResource(
                        R.string.w_parcels_tripValue,
                        formatDistance(trip.distanceKm, locale),
                        formatDuration((trip.hours * 60).roundToInt()),
                        formatSpeed(trip.speedKmh, locale),
                    ),
                )
            }
            formatDateTime(p.updatedAt, zone, Locale.getDefault())?.let { Fact(stringResource(R.string.w_parcels_columnUpdated), it) }
            p.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let { url ->
                FilledTonalButton({ openUrl(context, url) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.w_parcels_openOnCarrierSite))
                }
            }
        }
    }
}

@Composable
fun Fact(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** An item: its picture, else a parcel icon in the parcel's status colour. */
@Composable
fun ItemRow(item: Item, status: String?) {
    val locale = Locale.getDefault()
    val look = parcelLook(status ?: "unknown")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        val picture = resolveServerUrl(LocalServer.current, item.imageUrl)
        if (picture != null) {
            Picture(picture, look.icon, Modifier.size(48.dp))
        } else {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(look.container), contentAlignment = Alignment.Center) {
                Icon(ParcelIcon, null, tint = look.content, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                item.quantity?.takeIf { it > 1 }?.let { stringResource(R.string.quantity, it) },
                if (item.price != null && item.currency != null) formatMoney(item.price, item.currency, locale) else null,
            ).joinToString(" ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The parcel's picture from its items, else its carrier's logo or monogram (as the web). */
@Composable
fun ParcelPicture(app: App, p: Parcel, modifier: Modifier) {
    if (p.items.any { it.imageUrl != null }) {
        Picture(app.api.parcelPictureUrl(p.id), ParcelIcon, modifier)
    } else {
        CarrierTile(p.carrier, modifier)
    }
}


/** Any status by hand, or back to the carrier's (as the web's EditableStatus). */
@Composable
private fun StatusDialog(p: Parcel, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var chosen by remember { mutableStateOf(p.manualStatus) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.w_parcels_changeStatus)) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                val options = listOf<String?>(null) + listOf("registered", "in_transit", "out_for_delivery", "at_pickup_point", "delivered", "returning", "problem", "unknown")
                options.forEach { s ->
                    Row(Modifier.fillMaxWidth().clickable { chosen = s }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(chosen == s, { chosen = s })
                        Text(if (s == null) stringResource(R.string.w_parcels_fromCarrier, parcelStatusLabel(p.carrierStatus ?: p.status)) else parcelStatusLabel(s))
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ onSave(chosen) }) { Text(stringResource(R.string.w_parcels_saveStatus)) } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "Check now": asks every connection that knows the parcel again (online only). */
@Composable
private fun CheckCard(app: App, id: String) {
    var answer by remember { mutableStateOf<String?>(null) }
    val writer = rememberWriter {}
    val checking = stringResource(R.string.w_parcels_check_checking, "%s")
    val recent = stringResource(R.string.w_parcels_check_recent, "%s")
    val waiting = stringResource(R.string.w_parcels_check_waiting, "%s")
    val nothing = stringResource(R.string.w_parcels_check_nothing)
    val book = LocalCarriers.current
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.w_parcels_check_hint), style = MaterialTheme.typography.bodySmall)
            WriteGuard(app) { enabled ->
                OutlinedButton({
                    writer.run {
                        val r = app.api.write("POST", "api/v1/parcels/$id/check")
                        answer = checkAnswer(r, checking, recent, waiting, nothing) { book.find(it)?.name ?: it }
                        app.repo.refreshParcel(id)
                    }
                }, enabled = enabled) { Text(stringResource(R.string.w_parcels_check_button)) }
            }
            answer?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

/** The server's answer to "check now" in words; names are the connections asked. */
fun checkAnswer(
    r: kotlinx.serialization.json.JsonElement, checking: String, recent: String, waiting: String, nothing: String,
    nameOf: (String) -> String = { it },
): String {
    fun names(key: String) = r.arr(key).mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.let(nameOf) }.joinToString(", ")
    val lines = listOfNotNull(
        names("checking").takeIf { it.isNotEmpty() }?.let { checking.format(it) },
        names("recent").takeIf { it.isNotEmpty() }?.let { recent.format(it) },
        names("waiting").takeIf { it.isNotEmpty() }?.let { waiting.format(it) },
    )
    return lines.joinToString("\n").ifEmpty { nothing }
}

/** A server photo full screen, pinch to zoom; loaded through Coil with the bearer token. */
@Composable
fun PhotoViewer(url: String, description: String, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
                    }
                }
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                url, description, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
            )
        }
    }
}
