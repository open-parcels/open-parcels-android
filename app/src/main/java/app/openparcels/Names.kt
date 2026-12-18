package app.openparcels

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.util.Locale

/** The server's carrier list (names and logos), so ids like `dhl_deutsche_post` are never shown. */
class CarrierBook(private val byId: Map<String, CarrierInfo>, private val base: String?) {
    private val byAlias = byId.values.flatMap { c -> c.aliases.map { it.lowercase() to c } }.toMap()

    /** Every carrier the server knows, by name. */
    fun all(): List<CarrierInfo> = byId.values.sortedBy { it.name.lowercase() }

    fun find(id: String): CarrierInfo? = byId[id] ?: byId[id.lowercase()] ?: byAlias[id.lowercase()]

    /** The provider's display name; an id no provider knows is written out readably. */
    fun name(id: String): String = find(id)?.name ?: readableId(id)

    fun logoUrl(id: String): String? = resolveServerUrl(base, find(id)?.logo)

    companion object {
        val EMPTY = CarrierBook(emptyMap(), null)
    }
}

/** `dhl_deutsche_post` → "Dhl Deutsche Post": only for ids the server has no name for. */
fun readableId(id: String): String = id.split('_', '-', ' ').filter { it.isNotBlank() }
    .joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }

val LocalCarriers = compositionLocalOf { CarrierBook.EMPTY }

/** The server's address, to resolve the server-relative picture paths items carry. */
val LocalServer = compositionLocalOf<String?> { null }

private val BRAND = mapOf(
    "gls" to (Color(0xFF061AB1) to Color(0xFFFFD100)),
    "amazon" to (Color(0xFF232F3E) to Color(0xFFFF9900)),
    "postnl" to (Color(0xFFFF6200) to Color.White),
)

/** As the web: brand colours, else a hue from the id. */
fun monogramColors(id: String): Pair<Color, Color> {
    BRAND[id.lowercase()]?.let { return it }
    var hash = 0
    for (ch in id) hash = (hash * 31 + ch.code) % 360
    return Color.hsl(hash.toFloat(), 0.55f, 0.42f) to Color.White
}

fun initials(name: String): String {
    val words = name.split(Regex("[\\s_-]+")).filter { it.isNotEmpty() }
    val text = if (words.size > 1) words.joinToString("") { it.take(1) } else name
    return text.take(3)
}

/** A carrier's tile: its logo from the server, or a monogram in its colours. */
@Composable
fun CarrierTile(carrier: String, modifier: Modifier = Modifier) {
    val book = LocalCarriers.current
    val logo = book.logoUrl(carrier)
    var failed by remember(logo) { mutableStateOf(logo == null) }
    val (bg, fg) = monogramColors(carrier)
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(if (failed) bg else Color.White), contentAlignment = Alignment.Center) {
        if (failed) {
            Text(initials(book.name(carrier)), color = fg, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        } else {
            AsyncImage(logo, null, contentScale = ContentScale.Fit, onError = { failed = true }, modifier = Modifier.fillMaxSize().padding(8.dp))
        }
    }
}

@Composable
fun returnStatusLabel(status: String): String = stringResource(
    when (status) {
        "requested" -> R.string.w_returns_status_requested
        "label_created" -> R.string.w_returns_status_label_created
        "dropped_off" -> R.string.w_returns_status_dropped_off
        "in_transit" -> R.string.w_returns_status_in_transit
        "received" -> R.string.w_returns_status_received
        "refunded" -> R.string.w_returns_status_refunded
        "rejected" -> R.string.w_returns_status_rejected
        "cancelled" -> R.string.w_returns_status_cancelled
        else -> R.string.w_returns_status_expired
    },
)

@Composable
fun dropOffLabel(kind: String): String = stringResource(
    when (kind) {
        "shop" -> R.string.w_returns_kinds_shop
        "parcel_locker" -> R.string.w_returns_kinds_parcel_locker
        "post_office" -> R.string.w_returns_kinds_post_office
        "pickup" -> R.string.w_returns_kinds_pickup
        else -> R.string.w_returns_kinds_any
    },
)

@Composable
fun connectionKindLabel(kind: String): String = stringResource(
    when (kind) {
        "account" -> R.string.w_common_connectionKind_account
        "tracking" -> R.string.w_common_connectionKind_tracking
        "shop" -> R.string.w_common_connectionKind_shop
        else -> R.string.w_common_connectionKind_mail
    },
)

@Composable
fun lookupPhrase(state: String): String = stringResource(
    when (state) {
        "pending" -> R.string.w_common_lookupPhrase_pending
        "not_found" -> R.string.w_common_lookupPhrase_not_found
        else -> R.string.w_common_lookupPhrase_found
    },
)

@Composable
fun orderStatusLabel(status: String): String = stringResource(orderLook(status).label)

@Composable
fun parcelStatusLabel(status: String): String = stringResource(parcelLook(status).label)

@Composable
fun stopsAway(stops: Int, more: Boolean = false): String = when {
    // The carrier only gives a lower bound far away ("more than 10 stops").
    more -> pluralStringResource(R.plurals.w_parcels_stopsMoreAway, stops, stops)
    stops == 0 -> stringResource(R.string.w_parcels_nextStop)
    else -> pluralStringResource(R.plurals.w_parcels_stopsAway, stops, stops)
}

/** What one timeline line says, as the web's `entryText`. */
@Composable
fun timelineText(e: TimelineEntry): String = when (e.kind) {
    "order" -> if (e.value == "ordered") stringResource(R.string.w_parcels_timeline_orderPlaced)
    else stringResource(R.string.w_parcels_timeline_order, e.value?.let { orderStatusLabel(it) }.orEmpty())
    "status" -> e.status?.let { parcelStatusLabel(it) }.orEmpty()
    "tracking" -> e.text ?: if (e.status == "delivered") stringResource(R.string.w_parcels_timeline_delivered) else ""
    "live" -> when {
        e.stopsAway != null -> stopsAway(e.stopsAway, e.stopsMore)
        e.value == "delivered" -> stringResource(R.string.w_parcels_timeline_liveDelivered)
        e.value == "ended" -> stringResource(R.string.w_parcels_timeline_liveEnded)
        else -> stringResource(R.string.w_parcels_timeline_liveOnTheWay)
    }
    "return" -> stringResource(R.string.w_parcels_timeline_returnStatus, e.value?.let { returnStatusLabel(it) }.orEmpty())
    "refund" -> stringResource(if (e.value == "issued") R.string.w_parcels_timeline_refundIssued else R.string.w_parcels_timeline_refundPending)
    else -> e.text.orEmpty()
}

@Composable
fun timelineKindLabel(kind: String): String = stringResource(
    when (kind) {
        "order" -> R.string.w_parcels_timeline_kinds_order
        "tracking" -> R.string.w_parcels_timeline_kinds_tracking
        "live" -> R.string.w_parcels_timeline_kinds_live
        "return" -> R.string.w_parcels_timeline_kinds_return
        "refund" -> R.string.w_parcels_timeline_kinds_refund
        else -> R.string.w_parcels_timeline_kinds_status
    },
)
