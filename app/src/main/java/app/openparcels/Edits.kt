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

    /** true archives, false keeps it out of the archive, null returns it to automatic archiving. */
    @Serializable
    @SerialName("order_archived")
    data class OrderArchived(override val target: String, val archived: Boolean?) : Change

    @Serializable
    @SerialName("parcel_delete")
    data class DeleteParcel(override val target: String) : Change

    @Serializable
    @SerialName("order_delete")
    data class DeleteOrder(override val target: String) : Change

    @Serializable
    @SerialName("parcel_add")
    data class AddParcel(
        override val target: String,
        val trackingNumber: String,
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
        is Change.OrderArchived -> put("archived", change.archived?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: kotlinx.serialization.json.JsonNull)
        is Change.DeleteParcel, is Change.DeleteOrder -> Unit
        is Change.AddParcel -> {
            put("tracking_number", kotlinx.serialization.json.JsonPrimitive(change.trackingNumber))
            putNullable("label", change.label)
        }
    }
}.toString()

/** What the parcel looks like with [change] applied (the server would answer much the same). */
fun applyTo(p: Parcel, change: Change, now: Instant = Instant.now(), labelMode: String = "tracking_number"): Parcel = when (change) {
    is Change.ParcelLabel -> p.copy(label = change.label, displayName = change.label ?: defaultParcelName(p, labelMode))
    is Change.ParcelArchived -> p.copy(archivedAt = if (change.archived) p.archivedAt ?: now.toString() else null)
    is Change.ParcelManualStatus -> {
        val status = change.status ?: p.carrierStatus ?: p.status
        p.copy(manualStatus = change.status, status = status, delivered = status == "delivered" || p.carrierDelivered)
    }
    else -> p
}

fun applyTo(o: Order, change: Change): Order = when (change) {
    // Without a label the server names the order after its shop and number; shown that way until the sync.
    is Change.OrderLabel -> o.copy(label = change.label, displayName = change.label ?: "")
    is Change.OrderArchived -> when (change.archived) {
        true -> o.copy(archived = true, archiveMode = "archived")
        false -> o.copy(archived = false, archiveMode = "kept")
        // Automatic: archived once every parcel is (the cancelled/refunded rule waits for the server).
        null -> o.copy(archiveMode = "automatic", archived = o.parcels.isNotEmpty() && o.parcels.all { it.archivedAt != null })
    }
    else -> o
}

/** The server's name for a parcel without a label (settings → default parcel label). */
fun defaultParcelName(p: Parcel, labelMode: String): String =
    if (labelMode == "items" && p.items.isNotEmpty()) p.items.joinToString(", ") { it.title }.take(100) else p.trackingNumber

/** A parcel shown until the server has it: only what the user typed. */
fun placeholderParcel(add: Change.AddParcel, now: Instant = Instant.now()) = Parcel(
    id = add.target,
    carrier = "",
    trackingNumber = add.trackingNumber,
    status = "registered",
    label = add.label,
    displayName = add.label ?: add.trackingNumber,
    updatedAt = now.toString(),
)

/** Fetched parcels with the queued changes laid over them, so a sync never undoes an unsent edit. */
fun overlayParcels(server: List<Parcel>, queue: List<Change>, labelMode: String = "tracking_number"): List<Parcel> {
    val added = queue.filterIsInstance<Change.AddParcel>().map { placeholderParcel(it) }
    val deleted = queue.filterIsInstance<Change.DeleteParcel>().map { it.target }.toSet()
    return (server + added).filter { it.id !in deleted }.map { p -> queue.filter { it.target == p.id }.fold(p) { acc, c -> applyTo(acc, c, labelMode = labelMode) } }
}

fun overlayOrders(server: List<Order>, queue: List<Change>): List<Order> {
    val deleted = queue.filterIsInstance<Change.DeleteOrder>().map { it.target }.toSet()
    return server.filter { it.id !in deleted }.map { o -> queue.filter { it.target == o.id }.fold(o) { acc, c -> applyTo(acc, c) } }
}

/** May this login change anything? Anonymous readers and the reader role may not. */
fun canEdit(credentials: Credentials?): Boolean = credentials != null && !credentials.anonymous && credentials.role == "admin"

/** The list orders the web offers. */
enum class ParcelSort { UPDATED, NAME, STATUS, EXPECTED, CARRIER }

enum class OrderSort { PLACED, NAME, STATUS, TOTAL, RETURN_UNTIL }

private val STATUS_ORDER = listOf("problem", "out_for_delivery", "at_pickup_point", "in_transit", "registered", "returning", "unknown", "delivered")

/** As the server's delivery column sorts: when it arrived once delivered, else when it is expected. */
private fun deliveryKey(p: Parcel): String? = if (p.delivered) p.deliveredAt else p.expectedDays?.from ?: p.expectedFrom

/** `newestFirst`: the delivery column descending (the delivered view's default, as the web's `-expected`). */
fun sortParcels(list: List<Parcel>, sort: ParcelSort, carrierName: (String) -> String = { it }, newestFirst: Boolean = false): List<Parcel> = when (sort) {
    ParcelSort.UPDATED -> list.sortedByDescending { it.updatedAt }
    ParcelSort.NAME -> list.sortedBy { it.title.lowercase() }
    ParcelSort.STATUS -> list.sortedBy { STATUS_ORDER.indexOf(it.status).let { i -> if (i < 0) STATUS_ORDER.size else i } }
    ParcelSort.EXPECTED ->
        if (newestFirst) list.sortedWith(compareBy<Parcel, String?>(nullsLast(reverseOrder())) { deliveryKey(it) })
        else list.sortedWith(compareBy(nullsLast()) { deliveryKey(it) })
    ParcelSort.CARRIER -> list.sortedBy { carrierName(it.carrier).lowercase() }
}

/** As the server's order list sorts by status (orders/list-query.ts). */
private val ORDER_STATUS_ORDER = listOf("ordered", "partly_shipped", "shipped", "partly_delivered", "delivered", "problem", "cancelled")

fun sortOrders(list: List<Order>, sort: OrderSort): List<Order> = when (sort) {
    OrderSort.PLACED -> list.sortedByDescending { it.placedAt ?: it.updatedAt }
    OrderSort.NAME -> list.sortedBy { it.title.lowercase() }
    OrderSort.STATUS -> list.sortedBy { ORDER_STATUS_ORDER.indexOf(it.status).let { i -> if (i < 0) ORDER_STATUS_ORDER.size else i } }
    OrderSort.TOTAL -> list.sortedByDescending { it.total?.amount ?: -1.0 }
    OrderSort.RETURN_UNTIL -> list.sortedWith(compareBy(nullsLast()) { it.returnUntil })
}
