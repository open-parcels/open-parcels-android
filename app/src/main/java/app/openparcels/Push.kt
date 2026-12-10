package app.openparcels

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import java.io.IOException

/**
 * "Something changed, sync now" pings over UnifiedPush (a self-hosted distributor such as ntfy;
 * no Google services). A push carries no data: it only starts the sync worker.
 *
 * The server side does not exist yet. The app offers the endpoint at
 * `PUT /api/v1/push/endpoint` (proposed, see README "Push"); until the server answers it, the
 * setting says that the server needs support for it.
 */
object Push {
    const val INSTANCE = "default"

    enum class State { OFF, NO_DISTRIBUTOR, WAITING, REGISTERED, SERVER_UNSUPPORTED, FAILED }

    private val stateFlow = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = stateFlow
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun prefs(c: Context) = c.getSharedPreferences("push", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)

    fun load(c: Context) {
        val p = prefs(c)
        stateFlow.value = if (!p.getBoolean("enabled", false)) State.OFF
        else runCatching { State.valueOf(p.getString("state", State.WAITING.name)!!) }.getOrDefault(State.WAITING)
    }

    private fun set(c: Context, s: State) {
        prefs(c).edit { putString("state", s.name) }
        stateFlow.value = s
    }

    /** Registers with the current or default distributor (asks when there are several). */
    fun enable(activity: Activity) {
        prefs(activity).edit { putBoolean("enabled", true) }
        set(activity, State.WAITING)
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { ok ->
            if (ok) UnifiedPush.register(activity, INSTANCE, "open-parcels", null)
            else set(activity, State.NO_DISTRIBUTOR)
        }
    }

    fun disable(c: Context) {
        prefs(c).edit { putBoolean("enabled", false) }
        UnifiedPush.unregister(c, INSTANCE)
        stateFlow.value = State.OFF
        scope.launch { runCatching { App.of(c).api.unregisterPush() } }
    }

    /** Tells the server where to ping this device. */
    fun offer(c: Context, endpoint: String) {
        scope.launch {
            val app = App.of(c)
            if (app.tokens.current() == null) return@launch
            val body = buildJsonObject {
                put("endpoint", JsonPrimitive(endpoint))
                put("name", JsonPrimitive("Android · ${android.os.Build.MODEL}"))
            }.toString()
            set(c, try {
                app.api.registerPush(body)
                State.REGISTERED
            } catch (e: HttpException) {
                if (e.status == 404 || e.status == 405) State.SERVER_UNSUPPORTED else State.FAILED
            } catch (_: IOException) {
                State.FAILED
            })
        }
    }

    fun failed(c: Context) {
        prefs(c).edit { remove("endpoint") }
        set(c, State.FAILED)
    }

    fun endpointChanged(c: Context, endpoint: String?) {
        prefs(c).edit { putString("endpoint", endpoint) }
        if (endpoint != null) offer(c, endpoint)
    }

    /** After sign-in: offer the endpoint again to the (maybe new) server. */
    fun reoffer(c: Context) {
        if (!enabled(c)) return
        prefs(c).getString("endpoint", null)?.let { offer(c, it) }
    }
}

/** Receives endpoint changes and the "sync now" pings from the distributor. */
class OpenParcelsPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        Push.endpointChanged(applicationContext, endpoint.url)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        // The content is ignored on purpose: a ping only means "sync now".
        SyncWorker.runNow(applicationContext)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Push.failed(applicationContext)
    }

    override fun onUnregistered(instance: String) {
        Push.endpointChanged(applicationContext, null)
    }
}
