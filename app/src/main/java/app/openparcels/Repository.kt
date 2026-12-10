package app.openparcels

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Instant

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Failed(val offline: Boolean) : SyncState
}

/**
 * Fills the offline copy from the server and sends the queued changes first. One sync at a time.
 * A change the server refuses (gone, invalid, duplicate) is dropped: the server's version wins
 * and [notices] tells the UI.
 */
class Repository(private val api: Api, private val dao: CacheDao, private val onQueued: () -> Unit = {}) {
    private val mutex = Mutex()
    private val stateFlow = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = stateFlow.asStateFlow()
    val lastSync = dao.meta(META_LAST_SYNC)
    val pendingTargets = dao.pendingTargets()

    private val noticeFlow = MutableSharedFlow<Int>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val notices: SharedFlow<Int> = noticeFlow.asSharedFlow()

    suspend fun syncAll(): Boolean = mutex.withLock {
        stateFlow.value = SyncState.Running
        try {
            flushLocked()
            val parcels = api.parcels()
            val orders = api.orders()
            val queue = dao.pending().map { it.change() }
            dao.replaceParcels(overlayParcels(parcels, queue).map { it.toRow(full = false) })
            dao.replaceOrders(overlayOrders(orders, queue).map { it.toRow() })
            syncExtras()
            dao.putMeta(MetaRow(META_LAST_SYNC, Instant.now().toString()))
            stateFlow.value = SyncState.Idle
            true
        } catch (e: IOException) {
            stateFlow.value = SyncState.Failed(offline = e !is HttpException)
            false
        }
    }

    val carriers = dao.meta(META_CARRIERS)
    val mapLayers = dao.meta(META_MAP_LAYERS)
    val settings = dao.meta(META_SETTINGS)
    val returns = dao.meta(META_RETURNS)

    /** Any extra JSON kept offline under [key] (admin pages and the like). */
    fun cached(key: String) = dao.meta("json:$key")

    suspend fun store(key: String, json: String) = dao.putMeta(MetaRow("json:$key", json))

    /** Carrier names and logos, map layers and settings: kept as JSON for offline use. */
    private suspend fun syncExtras() {
        keep(META_CARRIERS) { ApiJson.encodeToString(ListSerializer(CarrierInfo.serializer()), api.carriers()) }
        keep(META_MAP_LAYERS) { ApiJson.encodeToString(MapLayers.serializer(), api.mapLayers()) }
        keep(META_SETTINGS) { ApiJson.encodeToString(AppSettings.serializer(), api.settings()) }
        keep(META_RETURNS) { api.json("api/v1/returns", mapOf("view" to "all")).toString() }
    }

    /** Stores what [fetch] returns; a refusal (e.g. a reader may not see it) keeps the old copy. */
    private suspend fun keep(key: String, fetch: suspend () -> String) {
        try {
            dao.putMeta(MetaRow(key, fetch()))
        } catch (e: HttpException) {
            if (e.status == 401) throw e
        }
    }

    /** A sync soon, through the worker (after an admin change that alters what lists show). */
    fun syncAllLater() = onQueued()

    /** Applies [change] to the offline copy now and queues it for the server. */
    suspend fun edit(change: Change) {
        when (change) {
            is Change.AddParcel -> dao.upsertParcels(listOf(placeholderParcel(change).toRow(full = false)))
            is Change.ParcelLabel, is Change.ParcelArchived, is Change.ParcelManualStatus ->
                dao.parcelNow(change.target)?.let { row -> dao.upsertParcels(listOf(applyTo(row.parcel(), change).toRow(row.full))) }
            is Change.OrderLabel, is Change.OrderArchived ->
                dao.orderNow(change.target)?.let { row -> dao.upsertOrders(listOf(applyTo(row.order(), change).toRow())) }
            is Change.DeleteParcel -> dao.deleteParcel(change.target)
            is Change.DeleteOrder -> dao.deleteOrder(change.target)
        }
        if (change is Change.DeleteParcel && isLocalId(change.target)) {
            // Never sent: forget the add and everything queued for it.
            dao.pending().filter { it.target == change.target }.forEach { dao.dequeue(it.seq) }
            return
        }
        dao.enqueue(change.toPending())
        onQueued()
    }

    /** Sends the queue in order; stops at the first network error and keeps the rest. */
    private suspend fun flushLocked() {
        for (row in dao.pending()) {
            // Re-read: an earlier AddParcel may have given this change its server id.
            val change = dao.pending().firstOrNull { it.seq == row.seq }?.change() ?: continue
            try {
                send(change)
            } catch (e: HttpException) {
                if (e.status !in REFUSED) throw e
                if (change is Change.AddParcel) dao.deleteParcel(change.target)
                noticeFlow.tryEmit(R.string.change_refused)
            }
            dao.dequeue(row.seq)
        }
    }

    private suspend fun send(change: Change) {
        if (isLocalId(change.target) && change !is Change.AddParcel) {
            throw HttpException(404, "not_found") // its parcel was refused: nothing to change
        }
        val body = requestBody(change)
        when (change) {
            is Change.ParcelLabel, is Change.ParcelArchived, is Change.ParcelManualStatus ->
                dao.upsertParcels(listOf(api.patchParcel(change.target, body).toRow(full = false)))
            is Change.OrderLabel, is Change.OrderArchived ->
                dao.upsertOrders(listOf(api.patchOrder(change.target, body).toRow()))
            is Change.DeleteParcel -> api.write("DELETE", "api/v1/parcels/${change.target}")
            is Change.DeleteOrder -> api.write("DELETE", "api/v1/orders/${change.target}")
            is Change.AddParcel -> {
                val created = api.addParcel(body)
                dao.deleteParcel(change.target)
                dao.upsertParcels(listOf(created.toRow(full = false)))
                retarget(change.target, created.id)
            }
        }
    }

    /** Later queued changes to a just-created parcel now name its server id. */
    private suspend fun retarget(local: String, real: String) {
        val moved = dao.pending().filter { it.target == local && it.change() !is Change.AddParcel }.map { row ->
            val c = when (val old = row.change()) {
                is Change.ParcelLabel -> old.copy(target = real)
                is Change.ParcelArchived -> old.copy(target = real)
                is Change.ParcelManualStatus -> old.copy(target = real)
                is Change.DeleteParcel -> old.copy(target = real)
                else -> old
            }
            c.toPending().copy(seq = row.seq)
        }
        if (moved.isNotEmpty()) dao.updatePending(moved)
    }

    /** Fetches one parcel's full history into the copy; offline the cached one stays. */
    suspend fun refreshParcel(id: String) {
        if (isLocalId(id)) return
        try {
            val queue = dao.pending().map { it.change() }.filter { it.target == id }
            val fresh = queue.fold(api.parcel(id)) { acc, c -> applyTo(acc, c) }
            dao.upsertParcels(listOf(fresh.toRow(full = true)))
        } catch (_: IOException) {
            // Shown from the offline copy.
        }
    }

    private companion object {
        const val META_LAST_SYNC = "last_sync"
        const val META_CARRIERS = "carriers"
        const val META_MAP_LAYERS = "map_layers"
        const val META_SETTINGS = "settings"
        const val META_RETURNS = "returns"

        /** Answers that mean "never": the change is dropped. Others (5xx, 401) retry later. */
        val REFUSED = setOf(400, 404, 409, 422)
    }
}
