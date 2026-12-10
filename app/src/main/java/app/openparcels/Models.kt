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
data class LoginInfo(val id: String, val name: String, val role: String, @SerialName("expires_at") val expiresAt: String)

@Serializable
data class IssuedTokens(
    @SerialName("access_token") val accessToken: String,
    @SerialName("access_expires_at") val accessExpiresAt: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("refresh_expires_at") val refreshExpiresAt: String,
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
)

@Serializable
data class ParcelOrderRef(
    val id: String,
    val shop: String,
    @SerialName("order_number") val orderNumber: String,
)

@Serializable
data class Place(val name: String? = null, val address: String? = null, val at: String? = null)

@Serializable
data class Prediction(val from: String, val to: String)

@Serializable
data class Parcel(
    val id: String,
    val carrier: String,
    @SerialName("tracking_number") val trackingNumber: String,
    val sender: String? = null,
    val receiver: String? = null,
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
    val orders: List<ParcelOrderRef> = emptyList(),
    @SerialName("updated_at") val updatedAt: String = "",
    val timeline: List<TimelineEntry> = emptyList(),
    val prediction: Prediction? = null,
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
)

@Serializable
data class OrderReturn(
    val id: String,
    val status: String,
    @SerialName("return_by") val returnBy: String? = null,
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
) {
    val title: String get() = displayName.ifBlank { label ?: "$shop $orderNumber" }

    /** The server's views (order-lifecycle.ts `inView`). */
    fun inView(view: OrderView): Boolean = when (view) {
        OrderView.OPEN -> !archived && status != "delivered"
        OrderView.DELIVERED -> !archived && status == "delivered"
        OrderView.ARCHIVED -> archived
    }
}

@Serializable
data class ApiError(val error: String = "", val message: String? = null)

enum class OrderView { OPEN, DELIVERED, ARCHIVED }

enum class ParcelView { ACTIVE, DELIVERED, ARCHIVED;

    fun matches(p: Parcel): Boolean = when (this) {
        ACTIVE -> p.active
        DELIVERED -> p.delivered && p.archivedAt == null
        ARCHIVED -> p.archivedAt != null
    }
}

@Serializable
data class SessionInfo(
    val authenticated: Boolean = false,
    val method: String = "anonymous",
    val role: String = "reader",
    @SerialName("reader_required") val readerRequired: Boolean = true,
    @SerialName("setup_required") val setupRequired: Boolean = false,
) {
    /** Reading works without any sign-in. */
    val openForReading: Boolean get() = !readerRequired && !setupRequired
}
