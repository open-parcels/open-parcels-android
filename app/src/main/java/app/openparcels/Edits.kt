package app.openparcels

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

/**
 * One change the user made, kept in the queue (Room) until the server took it. Each is applied
 * to the offline copy at once (optimistic) and again on top of every fetched list until sent.
 */
@Serializable
sealed interface Change {
    /** The parcel or order this change is about (a `local-…` id for a parcel not sent yet). */
    val target: String

    @Serializable
    @SerialName("parcel_label")
    data class ParcelLabel(override val target: String, val label: String?) : Change

    @Serializable
    @SerialName("parcel_archived")
    data class ParcelArchived(override val target: String, val archived: Boolean) : Change

    /** `delivered` sets the manual status, null hands the status back to the carrier. */
    @Serializable
    @SerialName("parcel_manual_status")
    data class ParcelManualStatus(override val target: String, val status: String?) : Change

    @Serializable
    @SerialName("order_label")
    data class OrderLabel(override val target: String, val label: String?) : Change

    @Serializable
    @SerialName("order_archived")
    data class OrderArchived(override val target: String, val archived: Boolean) : Change

    @Serializable
    @SerialName("parcel_add")
    data class AddParcel(
        override val target: String,
        val trackingNumber: String,
        val carrier: String?,
        val label: String?,
    ) : Change
}

fun newLocalId(): String = "local-" + UUID.randomUUID()

fun isLocalId(id: String) = id.startsWith("local-")

/** The JSON body the server's PATCH/POST expects for [change]. */
fun requestBody(change: Change): String = kotlinx.serialization.json.buildJsonObject {
    fun putNullable(key: String, value: String?) =
        put(key, if (value == null) kotlinx.serialization.json.JsonNull else kotlinx.serialization.json.JsonPrimitive(value))
    when (change) {
        is Change.ParcelLabel -> putNullable("label", change.label)
        is Change.ParcelArchived -> put("archived", kotlinx.serialization.json.JsonPrimitive(change.archived))
        is Change.ParcelManualStatus -> putNullable("manual_status", change.status)
        is Change.OrderLabel -> putNullable("label", change.label)
        is Change.OrderArchived -> put("archived", kotlinx.serialization.json.JsonPrimitive(change.archived))
        is Change.AddParcel -> {
            put("tracking_number", kotlinx.serialization.json.JsonPrimitive(change.trackingNumber))
            change.carrier?.let { put("carrier", kotlinx.serialization.json.JsonPrimitive(it)) }
            putNullable("label", change.label)
        }
    }
}.toString()

/** What the parcel looks like with [change] applied (the server would answer much the same). */
fun applyTo(p: Parcel, change: Change, now: Instant = Instant.now()): Parcel = when (change) {
    is Change.ParcelLabel -> p.copy(label = change.label, displayName = change.label ?: p.displayName)
    is Change.ParcelArchived -> p.copy(archivedAt = if (change.archived) p.archivedAt ?: now.toString() else null)
    is Change.ParcelManualStatus -> {
        val status = change.status ?: p.carrierStatus ?: p.status
        p.copy(manualStatus = change.status, status = status, delivered = status == "delivered" || p.carrierDelivered)
    }
    else -> p
}

fun applyTo(o: Order, change: Change): Order = when (change) {
    is Change.OrderLabel -> o.copy(label = change.label, displayName = change.label ?: o.displayName)
    is Change.OrderArchived -> o.copy(archived = change.archived)
    else -> o
}

/** A parcel shown until the server has it: only what the user typed. */
fun placeholderParcel(add: Change.AddParcel, now: Instant = Instant.now()) = Parcel(
    id = add.target,
    carrier = add.carrier.orEmpty(),
    trackingNumber = add.trackingNumber,
    status = "registered",
    label = add.label,
    displayName = add.label ?: add.trackingNumber,
    updatedAt = now.toString(),
)

/** Fetched parcels with the queued changes laid over them, so a sync never undoes an unsent edit. */
fun overlayParcels(server: List<Parcel>, queue: List<Change>): List<Parcel> {
    val added = queue.filterIsInstance<Change.AddParcel>().map { placeholderParcel(it) }
    return (server + added).map { p -> queue.filter { it.target == p.id }.fold(p) { acc, c -> applyTo(acc, c) } }
}

fun overlayOrders(server: List<Order>, queue: List<Change>): List<Order> =
    server.map { o -> queue.filter { it.target == o.id }.fold(o) { acc, c -> applyTo(acc, c) } }

/** May this login change anything? Anonymous readers and the reader role may not. */
fun canEdit(credentials: Credentials?): Boolean = credentials != null && !credentials.anonymous && credentials.role == "admin"
