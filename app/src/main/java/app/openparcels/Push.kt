package app.openparcels

import android.app.Activity
import android.content.Context
import android.util.Base64
import androidx.core.content.edit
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
import java.security.SecureRandom

/** What registering an endpoint with the server came to. */
enum class PushRegistration { REGISTERED, SERVER_TOO_OLD, FULL, NOT_HTTPS, FAILED }

/** The server's answer to `PUT /api/v1/push/endpoints/{id}` in words (404 = route missing = old server). */
fun pushOutcome(error: IOException?): PushRegistration = when {
    error == null -> PushRegistration.REGISTERED
    error is HttpException && error.status == 404 -> PushRegistration.SERVER_TOO_OLD
    error is HttpException && error.code == "too_many_push_endpoints" -> PushRegistration.FULL
    else -> PushRegistration.FAILED
}

/** A random installation id: 32 bytes, base64url without padding (43 characters, a capability). */
fun newInstallationId(random: SecureRandom = SecureRandom()): String {
    val bytes = ByteArray(32).also { random.nextBytes(it) }
    return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
}

/**
 * "Something changed, sync now" pings over UnifiedPush (a self-hosted distributor such as ntfy;
 * no Google services). A ping's content is ignored: any ping starts the sync worker.
 *
 * The endpoint goes to `PUT /api/v1/push/endpoints/{installation id}`; a server without the route
 * (404) keeps the "needs server support" label. It is registered again when the endpoint changes,
 * after sign-in and at every app start (the `PUT` is idempotent; the server drops an endpoint
 * after repeated failed pings), and removed on sign-out and when switched off.
 */
object Push {
    const val INSTANCE = "default"

    enum class State { OFF, NO_DISTRIBUTOR, WAITING, REGISTERED, SERVER_UNSUPPORTED, FULL, NOT_HTTPS, FAILED }

    private val stateFlow = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = stateFlow

    private fun prefs(c: Context) = c.getSharedPreferences("push", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)

    /** Generated once and kept; the server knows this device's endpoint under it. */
    fun installationId(c: Context): String {
        prefs(c).getString("installation", null)?.let { return it }
        val id = newInstallationId()
        prefs(c).edit { putString("installation", id) }
        return id
    }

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

    /** Switched off: the distributor and the server forget this device. */
    fun disable(c: Context) {
        prefs(c).edit { putBoolean("enabled", false) }
        UnifiedPush.unregister(c, INSTANCE)
        stateFlow.value = State.OFF
        App.of(c).scope.launch { unregister(c) }
    }

    /** DELETE the server's entry (sign-out, switched off); a missing route or entry is fine. */
    suspend fun unregister(c: Context) {
        if (!enabled(c) && prefs(c).getString("endpoint", null) == null) return
        try {
            App.of(c).api.unregisterPush(installationId(c))
        } catch (_: IOException) {
            // Offline or an old server: nothing to undo there.
        }
    }

    /** Tells the server where to ping this device. Only https endpoints are accepted. */
    fun offer(c: Context, endpoint: String) {
        val app = App.of(c)
        app.scope.launch {
            if (app.tokens.current() == null) return@launch
            if (!endpoint.startsWith("https://")) {
                set(c, State.NOT_HTTPS)
                return@launch
            }
            val body = buildJsonObject {
                put("endpoint", JsonPrimitive(endpoint.take(2048)))
                put("name", JsonPrimitive("Android · ${android.os.Build.MODEL}".take(100)))
            }.toString()
            val error = try {
                app.api.registerPush(installationId(c), body)
                null
            } catch (e: IOException) {
                e
            }
            set(c, when (pushOutcome(error)) {
                PushRegistration.REGISTERED -> State.REGISTERED
                PushRegistration.SERVER_TOO_OLD -> State.SERVER_UNSUPPORTED
                PushRegistration.FULL -> State.FULL
                PushRegistration.NOT_HTTPS -> State.NOT_HTTPS
                PushRegistration.FAILED -> State.FAILED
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

    /** After sign-in and at app start: offer the endpoint again to the (maybe new) server. */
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
