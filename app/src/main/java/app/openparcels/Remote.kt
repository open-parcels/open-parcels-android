package app.openparcels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import java.io.IOException

// Small accessors for the admin pages, which work on the server's JSON as it is.
fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject
fun JsonElement?.arr(key: String): List<JsonElement> = ((this as? JsonObject)?.get(key) as? JsonArray).orEmpty()
fun JsonElement?.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonElement?.bool(key: String): Boolean? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.booleanOrNull
fun JsonElement?.int(key: String): Int? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.intOrNull
fun JsonElement?.num(key: String): Double? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.doubleOrNull
fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
fun JsonElement?.text(key: String): String? = when (val v = (this as? JsonObject)?.get(key)) {
    null, JsonNull -> null
    is JsonPrimitive -> v.content
    else -> v.toString()
}

/** A page's server data: the offline copy at once, refreshed from the server on open and on [reload]. */
class Remote(val data: JsonElement?, val failed: Boolean, val reload: () -> Unit)

@Composable
fun rememberRemote(app: App, key: String, path: String, query: Map<String, String> = emptyMap()): Remote {
    val cached by remember(key) { app.repo.cached(key) }.collectAsStateWithLifecycle(null)
    var tick by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(key, tick) {
        failed = try {
            app.repo.store(key, app.api.json(path, query).toString())
            false
        } catch (_: IOException) {
            true
        }
    }
    val data = remember(cached) { cached?.let { runCatching { ApiJson.parseToJsonElement(it) }.getOrNull() } }
    return Remote(data, failed, reload = { tick++ })
}

/** Runs server writes for the admin pages: online only, errors shown in a dialog. */
class Writer(private val scope: CoroutineScope, private val onError: (String) -> Unit, private val onDone: () -> Unit) {
    fun run(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                onDone()
            } catch (e: HttpException) {
                onError(e.code.ifEmpty { "HTTP ${e.status}" })
            } catch (e: IOException) {
                onError(e.message ?: "offline")
            }
        }
    }
}

@Composable
fun rememberWriter(onDone: () -> Unit): Writer {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            confirmButton = { TextButton({ error = null }) { Text(stringResource(R.string.close)) } },
            title = { Text(stringResource(R.string.write_failed)) },
            text = { Text(errorText(message)) },
        )
    }
    return remember(onDone) { Writer(scope, { error = it }, onDone) }
}

/** The web's text for a server error code, else the code itself. */
@Composable
fun errorText(code: String): String = when (code) {
    "admin_required" -> stringResource(R.string.read_only_edits)
    "offline" -> stringResource(R.string.reconnecting)
    else -> code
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
