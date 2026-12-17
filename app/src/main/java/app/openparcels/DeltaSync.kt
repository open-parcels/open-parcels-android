package app.openparcels

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate

/**
 * One page of `GET /api/v1/sync` (the server's docs/sync.md): what changed after a cursor.
 * Parcels come without their history; their scans are listed under [events]. Connections are
 * not kept offline, so the page's `connections` are not read.
 */
@Serializable
data class SyncPage(
    val cursor: String,
    val more: Boolean = false,
    val parcels: List<Parcel> = emptyList(),
    val events: List<SyncEvent> = emptyList(),
    val orders: List<Order> = emptyList(),
    val returns: List<OrderReturn> = emptyList(),
    val deleted: List<SyncDeleted> = emptyList(),
) {
    /** The ids of [type] that were deleted or are no longer shown. */
    fun gone(type: SyncEntity): List<String> = deleted.filter { it.type == type }.map { it.id }
}

@Serializable
enum class SyncEntity {
    @SerialName("parcel") PARCEL,
    @SerialName("event") EVENT,
    @SerialName("order") ORDER,
    @SerialName("return") RETURN,
    @SerialName("connection") CONNECTION,
}

@Serializable
data class SyncDeleted(val type: SyncEntity, val id: String)

/** A parcel's scan as the sync lists it: a history entry with its own id and its parcel's. */
@Serializable
data class SyncEvent(
    val id: String,
    @SerialName("parcel_id") val parcelId: String,
    val timestamp: String,
    val status: String = "unknown",
    @SerialName("raw_status") val rawStatus: String = "",
    val location: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val provider: String? = null,
) {
    fun toRow() = EventRow(
        id = id,
        parcelId = parcelId,
        at = timestamp,
        json = ApiJson.encodeToString(
            HistoryEvent.serializer(),
            HistoryEvent(timestamp, status, rawStatus, location, latitude, longitude, provider = provider),
        ),
    )
}

/** A parcel's stored scans as its history, oldest first (the server's order). */
fun historyOf(rows: List<EventRow>): List<HistoryEvent> =
    rows.sortedWith(compareBy<EventRow>({ it.at }, { it.id.toLongOrNull() ?: 0L }))
        .map { ApiJson.decodeFromString(HistoryEvent.serializer(), it.json) }

/**
 * A parcel from a sync page (or the stored one, when only its scans changed) merged with what the
 * copy had. A fetched detail stays `full` (and keeps its history, which carries distances and
 * speeds) only while neither the parcel nor its scans changed; otherwise the history is rebuilt
 * from the stored scans and an open page fetches the detail again.
 */
fun mergeSyncedParcel(old: ParcelRow?, synced: Parcel, history: List<HistoryEvent>, eventsChanged: Boolean): ParcelRow {
    val stillFull = old != null && old.full && old.updatedAt == synced.updatedAt && !eventsChanged
    val kept = if (stillFull) runCatching { old.parcel().history }.getOrNull() else null
    val merged = mergeListParcel(old, synced.copy(history = kept ?: history))
    return if (kept == null && merged.full) merged.copy(full = false) else merged
}

/** The stored returns with a page's changes: replaced by id, deleted ones gone, newest first. */
fun mergeReturns(stored: List<OrderReturn>, changed: List<OrderReturn>, gone: Collection<String>): List<OrderReturn> {
    val byId = LinkedHashMap<String, OrderReturn>()
    stored.forEach { byId[it.id] = it }
    changed.forEach { byId[it.id] = it }
    gone.forEach { byId.remove(it) }
    return byId.values.sortedWith(compareByDescending<OrderReturn> { it.createdAt }.thenBy { it.id })
}

val ReturnsSerializer = ListSerializer(OrderReturn.serializer())

/** The kept returns JSON as a list; an unreadable or missing one as empty. */
fun decodeReturns(json: String?): List<OrderReturn> =
    json?.let { runCatching { ApiJson.decodeFromString(ReturnsSerializer, it) }.getOrNull() }.orEmpty()

/**
 * The status to show: a return not handed in by its return-by day reads `expired`. The server
 * does the same per answer, but a synced copy is not resent when the day passes (docs/sync.md).
 */
fun OrderReturn.presented(today: LocalDate = LocalDate.now()): OrderReturn {
    val awaiting = status == "requested" || status == "label_created"
    val by = returnBy?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
    return if (awaiting && by != null && by < today) copy(status = "expired") else this
}
