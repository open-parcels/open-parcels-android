package app.openparcels

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

enum class Outdated { APP, SERVER }

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    /** [outdated]: the server answered in a shape this app cannot read, and which side is older. */
    data class Failed(val offline: Boolean, val outdated: Outdated? = null) : SyncState
}

/**
 * Runs one sync with its state: Running while [block] runs, then Idle, or Failed for a network,
 * server, database or decoding error (an answer the app cannot read says so, not "offline"). A
 * cancelled sync never stays "Running".
 */
suspend fun trackSync(state: MutableStateFlow<SyncState>, block: suspend () -> Unit): Boolean {
    state.value = SyncState.Running
    try {
        block()
        state.value = SyncState.Idle
        return true
    } catch (e: CancellationException) {
        throw e
    } catch (_: ServerOutdatedException) {
        state.value = SyncState.Failed(offline = false, outdated = Outdated.SERVER)
        return false
    } catch (_: UnexpectedAnswerException) {
        state.value = SyncState.Failed(offline = false, outdated = Outdated.APP)
        return false
    } catch (e: IOException) {
        state.value = SyncState.Failed(offline = e !is HttpException)
        return false
    } catch (e: Exception) {
        // A database or decoding failure must not crash the worker or freeze "Syncing…".
        state.value = SyncState.Failed(offline = false)
        return false
    } finally {
        if (state.value == SyncState.Running) state.value = SyncState.Failed(offline = true)
    }
}

/** What one queued change's failure means for the queue. */
enum class Outcome { SENT, DROP, RETRY_LATER, STOP }

/**
 * How the queue treats a server answer for [change]: refusals that mean "never" drop it (a delete
 * of something already gone counts as done), a lost network stops the flush, the login problem
 * goes up, anything else is tried again later and parked after [MAX_ATTEMPTS]. A 2xx whose answer
 * cannot be read was applied: sent, so it is never sent again and never blocks the queue.
 */
fun outcomeOf(change: Change, error: IOException): Outcome = when {
    error is UnexpectedAnswerException -> Outcome.SENT
    error is LoginEndedException -> Outcome.STOP
    error !is HttpException -> Outcome.STOP
    error.status == 404 && (change is Change.DeleteParcel || change is Change.DeleteOrder) -> Outcome.SENT
    error.status == 401 -> Outcome.STOP
    error.status in setOf(400, 404, 409, 422) -> Outcome.DROP
    else -> Outcome.RETRY_LATER
}

/** The pending row after a failed try: one more attempt, parked when there were too many. */
fun afterFailure(row: PendingRow, code: String): PendingRow {
    val attempts = row.attempts + 1
    return row.copy(attempts = attempts, parked = attempts >= MAX_ATTEMPTS, lastError = code)
}

/**
 * Fills the offline copy from the server and sends the queued changes first. One sync at a time;
 * a sync asked for while one runs runs once more afterwards. Runs in the app's scope, so leaving
 * a screen never leaves it half done.
 */
class Repository(
    private val api: Api,
    private val db: CacheDb,
    private val scope: CoroutineScope,
    private val onQueued: () -> Unit = {},
) {
    private val dao = db.dao()
    private val mutex = Mutex()
    @Volatile private var rerun = false
    private val stateFlow = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = stateFlow.asStateFlow()
    val lastSync = dao.meta(META_LAST_SYNC)
    val pendingTargets = dao.pendingTargets()
    val pending = dao.pendingFlow()

    /** A message for the snackbar, kept until shown (also when a background sync produced it). */
    private val noticeState = MutableStateFlow<Int?>(null)
    val notice: StateFlow<Int?> = noticeState.asStateFlow()
    fun noticeShown() {
        noticeState.value = null
    }

    val carriers = dao.meta(META_CARRIERS)
    val mapLayers = dao.meta(META_MAP_LAYERS)
    val settings = dao.meta(META_SETTINGS)
    val returns = dao.meta(META_RETURNS)

    /** Any extra JSON kept offline under [key] (admin pages and the like). */
    fun cached(key: String) = dao.meta("json:$key")

    suspend fun store(key: String, json: String) = dao.putMeta(MetaRow("json:$key", json))

    /** The server id a parcel added offline got, once sent. */
    fun swappedId(local: String) = dao.meta("swap:$local")

    /** Starts a sync in the app's scope (pull to refresh, "Sync now"). */
    fun syncNow() {
        extrasWanted = true
        scope.launch { syncAll() }
    }

    suspend fun syncAll(): Boolean {
        if (mutex.isLocked) {
            rerun = true
            return false
        }
        var ok: Boolean
        do {
            rerun = false
            ok = mutex.withLock { syncOnce() }
        } while (rerun)
        return ok
    }

    private suspend fun syncOnce(): Boolean = trackSync(stateFlow) {
        if (!flushLocked()) {
            // The server is not reachable: keep the copy and the queue as they are.
            throw IOException("server not reachable")
        }
        try {
            val startedOver = pull()
            if (startedOver || extrasDue()) syncExtras()
        } catch (e: UnexpectedAnswerException) {
            throw outdatedServerOr(e)
        }
        dao.putMeta(MetaRow(META_LAST_SYNC, Instant.now().toString()))
    }

    /** An answer the app cannot read: is the server older than the app needs? Else the app is. */
    private suspend fun outdatedServerOr(e: UnexpectedAnswerException): IOException = try {
        api.serverVersion().let { if (serverOlderThan(it)) ServerOutdatedException(it) else e }
    } catch (_: IOException) {
        e
    }

    /**
     * Pulls what changed since the stored cursor through the server's delta sync, page by page;
     * without a cursor (first sync, or one the server can no longer continue) from the start.
     * Each page is stored with its cursor, so a sync cut short goes on where it stopped.
     * Returns whether it started from the beginning.
     */
    private suspend fun pull(): Boolean {
        var cursor = dao.metaNow(META_SYNC_CURSOR)
        var startedOver = cursor == null
        repeat(MAX_SYNC_PAGES) {
            val page = try {
                api.syncPage(cursor)
            } catch (e: HttpException) {
                // Older than the kept deletions, or the server was restored from a backup.
                if (e.status != 410 || cursor == null) throw e
                cursor = null
                startedOver = true
                api.syncPage(null)
            }
            storePage(page, fresh = cursor == null)
            cursor = page.cursor
            if (!page.more) return startedOver
        }
        return startedOver
    }

    /**
     * One sync page into the copy, with its cursor, in one transaction. The first page from the
     * start replaces the copy. The queue is read inside the transaction, so an edit made while the
     * page was fetched is laid over it instead of undone.
     */
    private suspend fun storePage(page: SyncPage, fresh: Boolean) = db.withTransaction {
        if (fresh) dao.clearCopy()
        val queue = dao.pending().map { it.change() }
        val labelMode = labelMode()
        val goneParcels = page.gone(SyncEntity.PARCEL)
        val goneEvents = page.gone(SyncEntity.EVENT)
        // Parcels whose scans changed: their history is rebuilt from the stored scans.
        val touched = page.events.map { it.parcelId }.toMutableSet()
        goneEvents.chunked(SQL_CHUNK).forEach { touched += dao.eventParcels(it) }
        dao.upsertEvents(page.events.map { it.toRow() })
        goneEvents.chunked(SQL_CHUNK).forEach { dao.deleteEvents(it) }
        goneParcels.chunked(SQL_CHUNK).forEach {
            dao.deleteParcels(it)
            dao.deleteEventsOf(it)
        }
        val synced = overlayParcels(page.parcels, queue, labelMode).associateBy { it.id }
        val ids = (synced.keys + touched) - goneParcels.toSet()
        val rows = ids.chunked(SQL_CHUNK).flatMap { chunk ->
            val old = dao.parcelsNow(chunk).associateBy { it.id }
            val scans = dao.eventsOf(chunk).groupBy { it.parcelId }
            chunk.mapNotNull { id ->
                // Only its scans changed: the stored parcel with the new history.
                val parcel = synced[id] ?: old[id]?.let { runCatching { it.parcel() }.getOrNull() } ?: return@mapNotNull null
                mergeSyncedParcel(old[id], parcel, historyOf(scans[id].orEmpty()), eventsChanged = id in touched)
            }
        }
        dao.upsertParcels(rows)
        page.gone(SyncEntity.ORDER).chunked(SQL_CHUNK).forEach { dao.deleteOrders(it) }
        dao.upsertOrders(overlayOrders(page.orders, queue).map { it.toRow() })
        val goneReturns = page.gone(SyncEntity.RETURN)
        if (fresh || page.returns.isNotEmpty() || goneReturns.isNotEmpty()) {
            val stored = if (fresh) emptyList() else decodeReturns(dao.metaNow(META_RETURNS))
            dao.putMeta(MetaRow(META_RETURNS, ApiJson.encodeToString(ReturnsSerializer, mergeReturns(stored, page.returns, goneReturns))))
        }
        dao.putMeta(MetaRow(META_SYNC_CURSOR, page.cursor))
    }

    private suspend fun labelMode(): String =
        dao.metaNow(META_SETTINGS)?.let { runCatching { ApiJson.decodeFromString(AppSettings.serializer(), it).parcelLabel }.getOrNull() }
            ?: "tracking_number"

    /**
     * Carrier names and logos, map layers and settings, kept as JSON for offline use. They are not
     * in the delta sync and rarely change: fetched after a sync from the start, when asked for
     * (Sync now, a settings event, an admin change) and otherwise at most once per [EXTRAS_MAX_AGE].
     */
    private suspend fun syncExtras() {
        extrasWanted = false
        keep(META_CARRIERS) { ApiJson.encodeToString(ListSerializer(CarrierInfo.serializer()), api.carriers()) }
        keep(META_MAP_LAYERS) { ApiJson.encodeToString(MapLayers.serializer(), api.mapLayers()) }
        keep(META_SETTINGS) { ApiJson.encodeToString(AppSettings.serializer(), api.settings()) }
        dao.putMeta(MetaRow(META_EXTRAS_AT, Instant.now().toString()))
    }

    @Volatile private var extrasWanted = false

    private suspend fun extrasDue(): Boolean {
        if (extrasWanted) return true
        val at = dao.metaNow(META_EXTRAS_AT)?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return true
        return Duration.between(at, Instant.now()) >= EXTRAS_MAX_AGE
    }

    /** The server's settings changed (live event): fetch them with the next sync, soon. */
    fun settingsChanged() {
        extrasWanted = true
        syncSoon()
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
    fun syncAllLater() {
        extrasWanted = true
        onQueued()
    }

    /** Applies [change] to the copy and queues it, in one transaction, in the app's scope. */
    fun submit(change: Change) {
        scope.launch { edit(change) }
    }

    suspend fun edit(change: Change) {
        val labelMode = labelMode()
        val queued = db.withTransaction {
            when (change) {
                is Change.AddParcel -> dao.upsertParcels(listOf(placeholderParcel(change).toRow(full = false)))
                is Change.ParcelLabel, is Change.ParcelArchived, is Change.ParcelManualStatus ->
                    dao.parcelNow(change.target)?.let { row ->
                        dao.upsertParcels(listOf(applyTo(row.parcel(), change, labelMode = labelMode).toRow(row.full)))
                    }
                is Change.OrderLabel, is Change.OrderArchived ->
                    dao.orderNow(change.target)?.let { row -> dao.upsertOrders(listOf(applyTo(row.order(), change).toRow())) }
                is Change.DeleteParcel -> dao.deleteParcel(change.target)
                is Change.DeleteOrder -> dao.deleteOrder(change.target)
            }
            if (change is Change.DeleteParcel && isLocalId(change.target)) {
                // Never sent: forget the add and everything queued for it.
                dao.pending().filter { it.target == change.target }.forEach { dao.dequeue(it.seq) }
                false
            } else {
                dao.enqueue(change.toPending())
                true
            }
        }
        if (queued) onQueued()
    }

    /** Throws a parked change away; the next sync shows the server's version again. */
    fun discard(seq: Long) {
        scope.launch {
            dao.dequeue(seq)
            onQueued()
        }
    }

    /**
     * Sends the queue in order. Returns false when the server could not be reached (nothing
     * fetched then). A change that keeps failing is parked so it no longer blocks the others.
     */
    private suspend fun flushLocked(): Boolean {
        for (row in dao.pending()) {
            if (row.parked) continue
            // Re-read: an earlier AddParcel may have given this change its server id.
            val current = dao.pending().firstOrNull { it.seq == row.seq } ?: continue
            val change = current.change()
            try {
                send(change)
                dao.dequeue(row.seq)
            } catch (e: IOException) {
                when (outcomeOf(change, e)) {
                    Outcome.SENT -> {
                        // An add whose answer was unreadable: the server's parcel comes with the sync.
                        if (change is Change.AddParcel) dao.deleteParcel(change.target)
                        dao.dequeue(row.seq)
                    }
                    Outcome.DROP -> {
                        if (change is Change.AddParcel && e is HttpException && e.status == 409 && recoverDuplicate(change)) {
                            dao.dequeue(row.seq)
                        } else {
                            if (change is Change.AddParcel) dao.deleteParcel(change.target)
                            dao.dequeue(row.seq)
                            noticeState.value = R.string.change_refused
                        }
                    }
                    Outcome.RETRY_LATER -> {
                        dao.updatePending(listOf(afterFailure(current, (e as? HttpException)?.code?.ifEmpty { null } ?: "HTTP ${(e as? HttpException)?.status}")))
                        // Later changes may depend on this one: try them on the next sync.
                        return true
                    }
                    Outcome.STOP -> if (e is HttpException || e is LoginEndedException) throw e else return false
                }
            }
        }
        return true
    }

    /**
     * A parcel "already tracked" after an add whose answer was lost: find it by its number and
     * hand the later queued changes over to it instead of dropping them.
     */
    private suspend fun recoverDuplicate(add: Change.AddParcel): Boolean {
        val found = try {
            api.findParcels(add.trackingNumber).firstOrNull { it.trackingNumber.equals(add.trackingNumber, ignoreCase = true) }
        } catch (_: IOException) {
            null
        } ?: return false
        dao.deleteParcel(add.target)
        dao.upsertParcels(listOf(found.toRow(full = false)))
        retarget(add.target, found.id)
        return true
    }

    private suspend fun send(change: Change) {
        if (isLocalId(change.target) && change !is Change.AddParcel) {
            throw HttpException(404, "not_found") // its parcel was refused: nothing to change
        }
        val body = requestBody(change)
        when (change) {
            is Change.ParcelLabel, is Change.ParcelArchived, is Change.ParcelManualStatus -> {
                val updated = api.patchParcel(change.target, body)
                dao.upsertParcels(listOf(mergeListParcel(dao.parcelNow(updated.id), updated)))
            }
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

    /** Later queued changes to a just-created parcel now name its server id; open screens follow. */
    private suspend fun retarget(local: String, real: String) {
        dao.putMeta(MetaRow("swap:$local", real))
        val moved = dao.pending().filter { it.target == local && it.change() !is Change.AddParcel }.map { row ->
            row.copy(target = real, json = ApiJson.encodeToString(Change.serializer(), retargeted(row.change(), real)))
        }
        if (moved.isNotEmpty()) dao.updatePending(moved)
    }

    private val soonPending = AtomicBoolean(false)

    /**
     * A delta sync shortly, for the live stream's events: a burst within [SYNC_SOON_MS] comes to
     * one sync, a steady stream to one per interval. Never blocks the caller.
     */
    fun syncSoon() {
        if (!soonPending.compareAndSet(false, true)) return
        scope.launch {
            delay(SYNC_SOON_MS)
            soonPending.set(false)
            syncAll()
        }
    }

    /** A parcel merged into another (live event): an open page of it follows to the one it became. */
    suspend fun merged(from: String, into: String) = dao.putMeta(MetaRow("swap:$from", into))

    /** A courier position from the live stream: the stored parcel's courier and route move at once. */
    suspend fun applyLivePosition(position: LivePosition) {
        val row = dao.parcelNow(position.parcelId) ?: return
        val parcel = row.parcel()
        val live = parcel.live ?: return
        val point = TrackPoint(position.at ?: Instant.now().toString(), position.latitude, position.longitude)
        val moved = parcel.copy(
            live = live.copy(latitude = position.latitude, longitude = position.longitude, stopsAway = position.stopsAway ?: live.stopsAway, stopsMore = if (position.stopsAway != null) position.stopsMore else live.stopsMore, speedKmh = position.speedKmh),
            courierTrack = (parcel.courierTrack + point).takeLast(MAX_TRACK_POINTS),
            location = Place(position.latitude, position.longitude, "courier", "exact", at = position.at, homeKm = position.homeKm),
        )
        dao.upsertParcels(listOf(moved.toRow(full = row.full)))
    }

    /** Fetches one parcel's full detail into the copy; offline the cached one stays. */
    suspend fun refreshParcel(id: String) {
        if (isLocalId(id)) return
        try {
            val queue = dao.pending().map { it.change() }.filter { it.target == id }
            val labelMode = labelMode()
            val fresh = queue.fold(api.parcel(id)) { acc, c -> applyTo(acc, c, labelMode = labelMode) }
            dao.upsertParcels(listOf(fresh.toRow(full = true)))
        } catch (e: HttpException) {
            if (e.status == 404) dao.deleteParcel(id)
        } catch (_: IOException) {
            // Shown from the offline copy.
        }
    }

    /** Forgets everything of the previous login: copy, queue, kept pages. */
    suspend fun clear() = dao.clearAll()

    private companion object {
        const val META_LAST_SYNC = "last_sync"
        const val META_CARRIERS = "carriers"
        const val META_MAP_LAYERS = "map_layers"
        const val META_SETTINGS = "settings"
        const val META_RETURNS = "returns"
        const val META_SYNC_CURSOR = "sync_cursor"
        const val META_EXTRAS_AT = "extras_at"
        val EXTRAS_MAX_AGE: Duration = Duration.ofHours(1)
        /** Bounds one sync: 10,000 pages of 500 changes. */
        const val MAX_SYNC_PAGES = 10_000
        const val SYNC_SOON_MS = 1_000L
        /** The web keeps the courier's route to the same length per pass; this bounds a long day. */
        const val MAX_TRACK_POINTS = 500
    }
}

/** [change] aimed at [target] instead (after an offline add got its server id). */
fun retargeted(change: Change, target: String): Change = when (change) {
    is Change.ParcelLabel -> change.copy(target = target)
    is Change.ParcelArchived -> change.copy(target = target)
    is Change.ParcelManualStatus -> change.copy(target = target)
    is Change.DeleteParcel -> change.copy(target = target)
    else -> change
}
