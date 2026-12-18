package app.openparcels

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The server's JSON, as in docs/openapi.json of open-parcels. Unknown fields are ignored. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
data class LoginInfo(val id: String, val name: String, val role: String)

@Serializable
data class IssuedTokens(
    @SerialName("access_token") val accessToken: String,
    @SerialName("access_expires_at") val accessExpiresAt: String,
    @SerialName("refresh_token") val refreshToken: String,
    val login: LoginInfo,
)

@Serializable
data class DayRange(val from: String, val to: String)

@Serializable
data class Item(
    val title: String,
    @SerialName("image_url") val imageUrl: String? = null,
    val url: String? = null,
    val quantity: Int? = null,
    val price: Double? = null,
    val currency: String? = null,
    @SerialName("parcel_id") val parcelId: String? = null,
)

@Serializable
data class HistoryEvent(
    val timestamp: String,
    val status: String = "unknown",
    @SerialName("raw_status") val rawStatus: String = "",
    val location: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** km from home and km/h from the scan before, worked out by the server. */
    @SerialName("home_km") val homeKm: Double? = null,
    @SerialName("speed_kmh") val speedKmh: Int? = null,
    /** The connection whose source reported this scan (decision record 0008); null for old scans. */
    val provider: String? = null,
)

@Serializable
data class TimelineEntry(
    val at: String,
    val kind: String,
    val value: String? = null,
    val status: String? = null,
    val text: String? = null,
    val location: String? = null,
    @SerialName("stops_away") val stopsAway: Int? = null,
    /** `live`: [stopsAway] is only a lower bound ("more than N stops"). */
    @SerialName("stops_more") val stopsMore: Boolean = false,
    /** `tracking`: straight-line km from the scan before with coordinates; null under 1 km. */
    @SerialName("distance_km") val distanceKm: Double? = null,
    /** `tracking`: the connection whose source reported the scan; null when not known. */
    val provider: String? = null,
)

@Serializable
data class ParcelOrderRef(
    val id: String,
    val shop: String,
    @SerialName("order_number") val orderNumber: String,
    val items: List<Item> = emptyList(),
)

@Serializable
data class Place(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val source: String = "event",
    val precision: String = "area",
    val name: String? = null,
    val address: String? = null,
    val at: String? = null,
    /** Straight-line km from the home location, worked out by the server; null without a home. */
    @SerialName("home_km") val homeKm: Double? = null,
)

@Serializable
data class LiveState(
    val state: String,
    @SerialName("stops_away") val stopsAway: Int? = null,
    /** [stopsAway] is only a lower bound: the carrier says "more than N stops". */
    @SerialName("stops_more") val stopsMore: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** km/h over the courier's last two minutes; null when not known. */
    @SerialName("speed_kmh") val speedKmh: Int? = null,
    val message: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class ParcelConnection(
    @SerialName("connection_id") val connectionId: String,
    val provider: String,
    val label: String,
    val kind: String,
    val role: String,
    @SerialName("read_by") val readBy: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String = "",
    /** Tracking sources (decision record 0008): unticked, so not asked about this parcel. */
    val ignored: Boolean = false,
    /** What the source last said: `found`, `empty`, `not_found`, or null before it answered. */
    val answer: String? = null,
    @SerialName("answered_at") val answeredAt: String? = null,
    /** A ticked tracking source: when it asks about the parcel next; null when unknown. */
    @SerialName("next_ask_at") val nextAskAt: String? = null,
    /** The source whose status and dates count; the others only add scans it lacks. */
    val lead: Boolean = false,
)

@Serializable
data class Lookup(val state: String = "found", val since: String? = null, @SerialName("checked_at") val checkedAt: String? = null)

@Serializable
data class PredictionStep(
    val kind: String = "tracking",
    val at: String = "",
    val text: String? = null,
    val status: String? = null,
    @SerialName("stops_away") val stopsAway: Int? = null,
    val location: String? = null,
    @SerialName("distance_km") val distanceKm: Double? = null,
)

@Serializable
data class Prediction(
    val from: String,
    val to: String,
    val at: String = "",
    val step: PredictionStep = PredictionStep(),
    val basis: String = "step",
    @SerialName("usual_minutes") val usualMinutes: Int = 0,
    val samples: Int = 0,
    val differs: Boolean = false,
)

/** The way so far: straight-line km, hours from the first place to the newest, the average. */
@Serializable
data class Trip(
    @SerialName("distance_km") val distanceKm: Double,
    val hours: Double,
    @SerialName("speed_kmh") val speedKmh: Int,
)

@Serializable
data class TrackPoint(
    val at: String,
    val latitude: Double,
    val longitude: Double,
    /** km from home and km/h from the position before, worked out by the server. */
    @SerialName("home_km") val homeKm: Double? = null,
    @SerialName("speed_kmh") val speedKmh: Int? = null,
)

@Serializable
data class CarrierInfo(val id: String, val name: String, val logo: String? = null, val aliases: List<String> = emptyList())

@Serializable
data class Parcel(
    val id: String,
    val carrier: String,
    @SerialName("tracking_number") val trackingNumber: String,
    val sender: String? = null,
    val status: String = "unknown",
    @SerialName("raw_status") val rawStatus: String? = null,
    val delivered: Boolean = false,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("expected_from") val expectedFrom: String? = null,
    @SerialName("expected_to") val expectedTo: String? = null,
    @SerialName("expected_days") val expectedDays: DayRange? = null,
    val pickup: Boolean = false,
    @SerialName("pickup_point") val pickupPoint: String? = null,
    val history: List<HistoryEvent> = emptyList(),
    val url: String? = null,
    val direction: String = "receiving",
    val label: String? = null,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("archived_at") val archivedAt: String? = null,
    @SerialName("manual_status") val manualStatus: String? = null,
    @SerialName("carrier_status") val carrierStatus: String? = null,
    @SerialName("carrier_delivered") val carrierDelivered: Boolean = false,
    val items: List<Item> = emptyList(),
    val location: Place? = null,
    @SerialName("last_scan") val lastScan: Place? = null,
    val live: LiveState? = null,
    /** How it travels (plane, ship, heli, train, bike, van, truck, unknown), from the server. */
    val transport: String = "unknown",
    @SerialName("delivery_photo") val deliveryPhoto: String? = null,
    val connections: List<ParcelConnection> = emptyList(),
    val lookup: Lookup = Lookup(),
    @SerialName("courier_track") val courierTrack: List<TrackPoint> = emptyList(),
    val orders: List<ParcelOrderRef> = emptyList(),
    @SerialName("updated_at") val updatedAt: String = "",
    val timeline: List<TimelineEntry> = emptyList(),
    val prediction: Prediction? = null,
    val trip: Trip? = null,
) {
    /** Not delivered and not archived: the server's meaning of `active`. */
    val active: Boolean get() = !delivered && archivedAt == null
    val title: String get() = displayName.ifBlank { label ?: trackingNumber }
}

@Serializable
data class Money(val amount: Double, val currency: String, val partial: Boolean = false)

@Serializable
data class OrderParcel(
    val id: String,
    val carrier: String,
    @SerialName("tracking_number") val trackingNumber: String,
    @SerialName("display_name") val displayName: String = "",
    val status: String = "unknown",
    val delivered: Boolean = false,
    @SerialName("delivered_at") val deliveredAt: String? = null,
    @SerialName("expected_days") val expectedDays: DayRange? = null,
    @SerialName("archived_at") val archivedAt: String? = null,
    val location: Place? = null,
)

@Serializable
data class DropOff(val carrier: String? = null, val kind: String = "any", val description: String? = null)

@Serializable
data class ReturnCost(val free: Boolean = false, val amount: Double? = null, val currency: String? = null)

@Serializable
data class Refund(val amount: Double? = null, val currency: String? = null, val status: String = "pending")

@Serializable
data class ReturnItem(val title: String)

@Serializable
data class OrderReturn(
    val id: String,
    @SerialName("order_id") val orderId: String = "",
    val shop: String = "",
    @SerialName("order_number") val orderNumber: String = "",
    val status: String,
    val reason: String? = null,
    @SerialName("return_by") val returnBy: String? = null,
    @SerialName("drop_off") val dropOff: List<DropOff> = emptyList(),
    val cost: ReturnCost? = null,
    @SerialName("label_url") val labelUrl: String? = null,
    val carrier: String? = null,
    @SerialName("tracking_number") val trackingNumber: String? = null,
    @SerialName("parcel_id") val parcelId: String? = null,
    val refund: Refund? = null,
    val items: List<ReturnItem> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class Order(
    val id: String,
    val shop: String,
    @SerialName("order_number") val orderNumber: String,
    val label: String? = null,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("placed_at") val placedAt: String? = null,
    val status: String = "ordered",
    val digital: Boolean = false,
    val archived: Boolean = false,
    @SerialName("parcel_count") val parcelCount: Int = 0,
    @SerialName("delivered_count") val deliveredCount: Int = 0,
    val total: Money? = null,
    val items: List<Item> = emptyList(),
    @SerialName("return_until") val returnUntil: String? = null,
    val url: String? = null,
    val returns: List<OrderReturn> = emptyList(),
    val parcels: List<OrderParcel> = emptyList(),
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("archive_mode") val archiveMode: String = "automatic",
) {
    val title: String get() = displayName.ifBlank { label ?: "$shop $orderNumber" }

    /** The server's views (order-lifecycle.ts `inView`). */
    fun inView(view: OrderView): Boolean = when (view) {
        OrderView.OPEN -> !archived && status != "delivered"
        OrderView.DELIVERED -> !archived && status == "delivered"
        OrderView.ARCHIVED -> archived
        OrderView.ALL -> true
    }
}

@Serializable
data class ApiError(val error: String = "", val message: String? = null)

enum class OrderView { OPEN, DELIVERED, ARCHIVED, ALL }

enum class ParcelView { ACTIVE, DELIVERED, ARCHIVED, ALL;

    fun matches(p: Parcel): Boolean = when (this) {
        ACTIVE -> p.active
        DELIVERED -> p.delivered && p.archivedAt == null
        ARCHIVED -> p.archivedAt != null
        ALL -> true
    }
}

@Serializable
data class SessionInfo(
    val authenticated: Boolean = false,
    val method: String = "anonymous",
    val role: String = "reader",
    @SerialName("reader_required") val readerRequired: Boolean = true,
    @SerialName("setup_required") val setupRequired: Boolean = false,
    /** The server's version, also without signing in: the app checks it before sending a password. */
    val version: String = "",
) {
    /** Reading works without any sign-in. */
    val openForReading: Boolean get() = !readerRequired && !setupRequired
}

@Serializable
data class MapLayer(
    val id: String,
    val label: String,
    val kind: String,
    @SerialName("max_zoom") val maxZoom: Int = 18,
    val attribution: String = "",
)

@Serializable
data class MapLayers(
    val layers: List<MapLayer> = emptyList(),
    @SerialName("default_base") val defaultBase: String = "",
    @SerialName("default_overlay") val defaultOverlay: String? = null,
)

@Serializable
data class Home(
    val latitude: Double,
    val longitude: Double,
    val label: String? = null,
    val postcode: String? = null,
    val country: String? = null,
)

@Serializable
data class AppSettings(val home: Home? = null, @SerialName("parcel_label") val parcelLabel: String = "tracking_number")

/** HTML attribution from the server as plain text ("© OpenStreetMap contributors"). */
fun plainText(html: String): String =
    html.replace(Regex("<[^>]+>"), "").replace("&copy;", "©").replace("&amp;", "&").replace("&nbsp;", " ").trim()
