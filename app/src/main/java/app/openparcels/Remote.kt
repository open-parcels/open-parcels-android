package app.openparcels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException

// Small accessors for the admin pages, which work on the server's JSON as it is.
fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
fun JsonElement?.arr(key: String): List<JsonElement> = ((this as? JsonObject)?.get(key) as? JsonArray).orEmpty()
fun JsonElement?.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonElement?.bool(key: String): Boolean? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.booleanOrNull
fun JsonElement?.int(key: String): Int? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.intOrNull
fun JsonElement?.long(key: String): Long? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.longOrNull
fun JsonElement?.num(key: String): Double? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
fun JsonElement?.text(key: String): String? = when (val v = (this as? JsonObject)?.get(key)) {
    null, JsonNull -> null
    is JsonPrimitive -> v.content
    else -> v.toString()
}

/** A page's server data: the offline copy at once, refreshed from the server on open and on [reload]. */
class Remote(val data: JsonElement?, val failed: Boolean, val loading: Boolean, val reload: () -> Unit)

@Composable
fun rememberRemote(app: App, key: String, path: String, query: Map<String, String> = emptyMap()): Remote {
    val cached by remember(key) { app.repo.cached(key) }.collectAsStateWithLifecycle(null)
    var tick by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(key, tick) {
        loading = true
        failed = try {
            app.repo.store(key, app.api.json(path, query).toString())
            false
        } catch (_: IOException) {
            true
        }
        loading = false
    }
    val data = remember(cached) { cached?.let { runCatching { ApiJson.parseToJsonElement(it) }.getOrNull() } }
    return Remote(data, failed, loading, reload = { tick++ })
}

/** Loading and error lines for a page's server data (with "try again"). */
@Composable
fun RemoteStatus(remote: Remote) {
    when {
        remote.data == null && remote.loading -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 8.dp).then(Modifier))
            Text(stringResource(R.string.loading))
        }
        remote.failed -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.load_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(remote.reload) { Text(stringResource(R.string.retry)) }
        }
    }
}

/** Runs server writes for the admin pages: online only, errors shown in a dialog. */
class Writer(private val scope: CoroutineScope, private val onError: (Pair<String, String?>) -> Unit, private val onDone: () -> Unit) {
    fun run(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                onDone()
            } catch (e: HttpException) {
                onError(e.code to e.serverMessage)
            } catch (_: IOException) {
                onError("offline" to null)
            }
        }
    }
}

@Composable
fun rememberWriter(onDone: () -> Unit): Writer {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<Pair<String, String?>?>(null) }
    error?.let { (code, message) ->
        AlertDialog(
            onDismissRequest = { error = null },
            confirmButton = { TextButton({ error = null }) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.write_failed)) },
            text = { Text(errorText(code, message)) },
        )
    }
    return remember(onDone) { Writer(scope, { error = it }, onDone) }
}

/** The web's text for a server error code (errors.byCode), or null for an unknown code. */
fun errorRes(code: String): Int? = when (code) {
    "unauthorized" -> R.string.w_errors_byCode_unauthorized
    "forbidden" -> R.string.w_errors_byCode_forbidden
    "csrf" -> R.string.w_errors_byCode_csrf
    "admin_required" -> R.string.w_errors_byCode_admin_required
    "not_found" -> R.string.w_errors_byCode_not_found
    "invalid_request" -> R.string.w_errors_byCode_invalid_request
    "internal" -> R.string.w_errors_byCode_internal
    "invalid_range" -> R.string.w_errors_byCode_invalid_range
    "carrier_not_detected" -> R.string.w_errors_byCode_carrier_not_detected
    "duplicate" -> R.string.w_errors_byCode_duplicate
    "backup_failed" -> R.string.w_errors_byCode_backup_failed
    "delete_backup_failed" -> R.string.w_errors_byCode_delete_backup_failed
    "confirmation_required" -> R.string.w_errors_byCode_confirmation_required
    "invalid_setting" -> R.string.w_errors_byCode_invalid_setting
    "geocode_failed" -> R.string.w_errors_byCode_geocode_failed
    "tile" -> R.string.w_errors_byCode_tile
    "image" -> R.string.w_errors_byCode_image
    "too_many_attempts" -> R.string.w_errors_byCode_too_many_attempts
    "current_required" -> R.string.w_errors_byCode_current_required
    "invalid_password" -> R.string.w_errors_byCode_invalid_password
    "no_environment_password" -> R.string.w_errors_byCode_no_environment_password
    "already_set_up" -> R.string.w_errors_byCode_already_set_up
    "bad_setup_code" -> R.string.w_errors_byCode_bad_setup_code
    "wrong_password" -> R.string.w_errors_byCode_wrong_password
    "login_ended" -> R.string.w_errors_byCode_login_ended
    "sync_expired" -> R.string.w_errors_byCode_sync_expired
    "invalid_connection" -> R.string.w_errors_byCode_invalid_connection
    "connection_backing_off" -> R.string.w_errors_byCode_connection_backing_off
    "sign_in_expired" -> R.string.w_errors_byCode_sign_in_expired
    "sign_in_timeout" -> R.string.w_errors_byCode_sign_in_timeout
    "sign_in_refused" -> R.string.w_errors_byCode_sign_in_refused
    "sign_in_failed" -> R.string.w_errors_byCode_sign_in_failed
    "sign_in_wrong_step" -> R.string.w_errors_byCode_sign_in_wrong_step
    "sign_in_poll_too_soon" -> R.string.w_errors_byCode_sign_in_poll_too_soon
    "sign_in_unavailable" -> R.string.w_errors_byCode_sign_in_unavailable
    "sign_in_captcha" -> R.string.w_errors_byCode_sign_in_captcha
    "no_sign_in" -> R.string.w_errors_byCode_no_sign_in
    "no_such_action" -> R.string.w_errors_byCode_no_such_action
    "action_unavailable" -> R.string.w_errors_byCode_action_unavailable
    "action_cooldown" -> R.string.w_errors_byCode_action_cooldown
    "invalid_input" -> R.string.w_errors_byCode_invalid_input
    "job_running" -> R.string.w_errors_byCode_job_running
    "job_state" -> R.string.w_errors_byCode_job_state
    "invalid_consumer" -> R.string.w_errors_byCode_invalid_consumer
    "install_refused" -> R.string.w_errors_byCode_install_refused
    "tailscale_unavailable" -> R.string.w_errors_byCode_tailscale_unavailable
    "tailscale_signed_in" -> R.string.w_errors_byCode_tailscale_signed_in
    "tailscale_invalid" -> R.string.w_errors_byCode_tailscale_invalid
    "tailscale_failed" -> R.string.w_errors_byCode_tailscale_failed
    else -> null
}

/** What to tell the user: the web's text for [code], else the server's own message, else a general line. */
@Composable
fun errorText(code: String, message: String?): String {
    if (code == "offline") return stringResource(R.string.reconnecting)
    errorRes(code)?.let { return stringResource(it) }
    return message?.takeIf { it.isNotBlank() } ?: stringResource(R.string.write_failed)
}

/** Opens an http(s) address in the browser; anything else (or no browser) is ignored. */
fun openUrl(context: android.content.Context, url: String?) {
    if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, url.toUri()))
    } catch (_: android.content.ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}

/** A titled card; the admin pages are made of these. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Admin writes need the server: shown while offline or for readers instead of the controls. */
@Composable
fun WriteGuard(app: App, showNote: Boolean = true, content: @Composable (enabled: Boolean) -> Unit) {
    val online by app.online.online.collectAsStateWithLifecycle()
    val admin = remember { canEdit(app.tokens.current()) }
    content(online && admin)
    if (!showNote) return
    if (!admin) ReadOnlyNote()
    else if (!online) Text(stringResource(R.string.needs_connection), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
