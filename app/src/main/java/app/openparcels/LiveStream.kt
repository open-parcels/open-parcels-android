package app.openparcels

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The web UI's live event stream, kept open while the app is on screen (started and stopped by
 * the activity), so maps and lists change as fast as on the website: courier positions about every
 * 30 seconds, every other event at once. In the background, push pings and the hourly sync take
 * over. Reconnects with `Last-Event-ID`, so nothing in between is missed.
 */
class LiveStream(private val api: Api, private val repo: Repository, private val scope: CoroutineScope) {
    private var job: Job? = null
    private var lastEventId: String? = null

    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun run() {
        while (scope.isActive) {
            var wait = RETRY_MS
            try {
                api.openEvents(lastEventId).use { response ->
                    if (!response.isSuccessful) {
                        // A refusal (a proxy in front, the server restarting): push and the hourly sync still work.
                        wait = RETRY_SLOW_MS
                        throw IOException("events: HTTP ${response.code}")
                    }
                    val source = response.body?.source() ?: throw IOException("events: no body")
                    readEvents({ source.readUtf8Line() }) { id, type, data -> handle(id, type, data) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: LoginEndedException) {
                return
            } catch (_: IOException) {
                // Offline or the server restarted: the banner and the reconnect sync cover it.
            }
            delay(wait)
        }
    }

    /**
     * Never waits on the network: every change goes to one debounced delta sync, so a burst of
     * events is one small request and the stream keeps being read. An open parcel page fetches
     * its detail again once the sync marks it changed.
     */
    private suspend fun handle(id: String?, type: String, data: String) {
        if (id != null) lastEventId = id
        when (type) {
            "ping", "ready", "token.used", "job.progress" -> Unit
            "parcel.live_position" -> position(data)?.let { repo.applyLivePosition(it) }
            "settings.updated" -> repo.settingsChanged()
            "parcel.deleted" -> {
                mergedInto(data)?.let { (from, into) -> repo.merged(from, into) }
                repo.syncSoon()
            }
            else -> repo.syncSoon()
        }
    }

    companion object {
        private const val RETRY_MS = 5_000L
        private const val RETRY_SLOW_MS = 60_000L

        /** `parcel.deleted` of a parcel merged into another: (its id, the id it became). */
        fun mergedInto(data: String): Pair<String, String>? = runCatching {
            val o = ApiJson.parseToJsonElement(data).jsonObject
            val into = o["merged_into"]?.jsonPrimitive?.takeIf { it.isString }?.content ?: return null
            o["parcel"]!!.jsonObject["id"]!!.jsonPrimitive.content to into
        }.getOrNull()

        fun position(data: String): LivePosition? = runCatching {
            val o: JsonObject = ApiJson.parseToJsonElement(data).jsonObject
            LivePosition(
                parcelId = o["parcel_id"]!!.jsonPrimitive.content,
                latitude = o["latitude"]!!.jsonPrimitive.doubleOrNull!!,
                longitude = o["longitude"]!!.jsonPrimitive.doubleOrNull!!,
                stopsAway = o["stops_away"]?.jsonPrimitive?.intOrNull,
                stopsMore = o["stops_more"]?.jsonPrimitive?.booleanOrNull ?: false,
                speedKmh = o["speed_kmh"]?.jsonPrimitive?.intOrNull,
                homeKm = o["home_km"]?.jsonPrimitive?.doubleOrNull,
                at = o["position_at"]?.jsonPrimitive?.takeIf { it.isString }?.content,
            )
        }.getOrNull()

        /**
         * Reads server-sent events line by line until the stream ends: `id:`, `event:` and `data:`
         * fields, one event per blank line (comments and `retry:` are skipped).
         */
        suspend fun readEvents(nextLine: () -> String?, onEvent: suspend (id: String?, type: String, data: String) -> Unit) {
            var id: String? = null
            var type = "message"
            val data = StringBuilder()
            while (true) {
                val line = nextLine() ?: return
                when {
                    line.isEmpty() -> {
                        if (data.isNotEmpty()) onEvent(id, type, data.toString())
                        id = null
                        type = "message"
                        data.clear()
                    }
                    line.startsWith(":") -> Unit
                    else -> {
                        val name = line.substringBefore(':')
                        val value = line.substringAfter(':', "").removePrefix(" ")
                        when (name) {
                            "id" -> id = value
                            "event" -> type = value
                            "data" -> { if (data.isNotEmpty()) data.append('\n'); data.append(value) }
                        }
                    }
                }
            }
        }
    }
}

/** A courier position from `parcel.live_position` (never stored by the server, never replayed). */
data class LivePosition(val parcelId: String, val latitude: Double, val longitude: Double, val stopsAway: Int?, val at: String?, val speedKmh: Int? = null, val homeKm: Double? = null, val stopsMore: Boolean = false)
