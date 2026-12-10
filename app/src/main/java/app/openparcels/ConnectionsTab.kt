package app.openparcels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.ZoneId
import java.util.Locale

/** Sources: carrier accounts, shops, tracking services and inboxes (the web's ConnectionsPage). */
@Composable
fun ConnectionsTab(app: App) {
    val connections = rememberRemote(app, "connections", "api/v1/connections")
    val carriers = rememberRemote(app, "carriers-full", "api/v1/carriers")
    val inbox = rememberRemote(app, "inbox-form", "api/v1/inbox-form")
    var adding by remember { mutableStateOf(false) }
    val writer = rememberWriter { connections.reload() }
    if (adding) AddConnectionDialog(carriers.data, inbox.data, { adding = false }) { body ->
        adding = false
        writer.run { app.api.write("POST", "api/v1/connections", body.toString()) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RemoteStatus(connections)
        WriteGuard(app) { enabled -> Button({ adding = true }, enabled = enabled) { Text(stringResource(R.string.w_connections_add)) } }
        val list = connections.data.list()
        if (list.isEmpty()) Text(stringResource(R.string.w_connections_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        list.forEach { c -> ConnectionCard(app, c, carriers.data, inbox.data, connections.reload) }
    }
}

/** The carrier list entry (config/secret schemas, kinds, actions) for a provider id. */
fun carrierEntry(carriers: JsonElement?, provider: String): JsonObject? =
    carriers.list().firstOrNull { it.str("id") == provider } as? JsonObject

@Composable
fun connectionStateLabel(state: String?): String = stringResource(
    when (state) {
        "ok" -> R.string.w_common_connectionState_ok
        "idle" -> R.string.w_common_connectionState_idle
        "needs_sign_in" -> R.string.w_common_connectionState_needs_sign_in
        "disabled" -> R.string.w_common_connectionState_disabled
        else -> R.string.w_common_connectionState_error
    },
)

private fun connectionStateColour(state: String?) = when (state) {
    "ok" -> "delivered"
    "idle" -> "registered"
    "needs_sign_in" -> "out_for_delivery"
    "disabled" -> "unknown"
    else -> "problem"
}

@Composable
fun stateReasonText(reason: String?): String? = when (reason) {
    null -> null
    "not_run_yet" -> stringResource(R.string.w_connections_stateReasons_not_run_yet)
    "not_signed_in_yet" -> stringResource(R.string.w_connections_stateReasons_not_signed_in_yet)
    "sign_in_rejected" -> stringResource(R.string.w_connections_stateReasons_sign_in_rejected)
    "sign_in_unreadable" -> stringResource(R.string.w_connections_stateReasons_sign_in_unreadable)
    "imported_without_sign_in" -> stringResource(R.string.w_connections_stateReasons_imported_without_sign_in)
    "rate_limited" -> stringResource(R.string.w_connections_stateReasons_rate_limited)
    "captcha" -> stringResource(R.string.w_connections_stateReasons_captcha)
    "invalid_config" -> stringResource(R.string.w_connections_stateReasons_invalid_config)
    "postcode_missing" -> stringResource(R.string.w_connections_stateReasons_postcode_missing)
    "postcode_unsuitable" -> stringResource(R.string.w_connections_stateReasons_postcode_unsuitable)
    "country_missing" -> stringResource(R.string.w_connections_stateReasons_country_missing)
    "provider_missing" -> stringResource(R.string.w_connections_stateReasons_provider_missing)
    "update_failed" -> stringResource(R.string.w_connections_stateReasons_update_failed)
    "provider_idle" -> stringResource(R.string.w_connections_stateReasons_provider_idle)
    "inbox_sign_in_rejected" -> stringResource(R.string.w_connections_stateReasons_inbox_sign_in_rejected)
    "inbox_settings_invalid" -> stringResource(R.string.w_connections_stateReasons_inbox_settings_invalid)
    "inbox_unreachable" -> stringResource(R.string.w_connections_stateReasons_inbox_unreachable)
    else -> stringResource(R.string.w_connections_stateReasons_update_failed)
}

@Composable
private fun ConnectionCard(app: App, c: JsonElement, carriers: JsonElement?, inbox: JsonElement?, reload: () -> Unit) {
    val book = LocalCarriers.current
    val id = c.str("id") ?: return
    val label = c.str("label").orEmpty()
    val provider = c.str("provider").orEmpty()
    val kind = c.str("kind").orEmpty()
    val state = c.str("state")
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val writer = rememberWriter(reload)
    var dialog by remember { mutableStateOf<String?>(null) }
    val entry = if (kind == "mail") inbox as? JsonObject else carrierEntry(carriers, provider)
    when (dialog) {
        "edit" -> EditConnectionDialog(label, fieldsOf(entry?.get("config_schema")), c.obj("config"), { dialog = null }) { body ->
            dialog = null
            writer.run { app.api.write("PATCH", "api/v1/connections/$id", body.toString()) }
        }
        "signin" -> SignInDialog(app, id, label, kind == "mail", entry) { dialog = null; reload() }
        "actions" -> ActionsDialog(app, id, label) { dialog = null; reload() }
        "clear" -> ClearConnectionDialog(app, id, label) { dialog = null; reload() }
        "remove" -> ConfirmDialog(stringResource(R.string.w_connections_removeQuestion, label), stringResource(R.string.w_connections_remove), { dialog = null }) {
            dialog = null
            writer.run { app.api.write("DELETE", "api/v1/connections/$id") }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CarrierTile(provider, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (kind == "mail") stringResource(R.string.w_connections_inboxName) else book.name(provider)) + " · " + connectionKindLabel(kind),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(parcelLook(connectionStateColour(state)), labelText = connectionStateLabel(state))
            }
            stateReasonText(c.str("state_reason"))?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            c.str("carrier_message")?.let { Text(stringResource(R.string.w_connections_carrierMessage, it), style = MaterialTheme.typography.bodySmall) }
            listOf(
                R.string.w_connections_lastRun to c.str("last_run_at"),
                R.string.w_connections_lastSuccess to c.str("last_ok_at"),
                R.string.w_connections_nextRun to c.str("next_run_at"),
            ).forEach { (l, at) -> formatDateTime(at, zone, locale)?.let { Text("${stringResource(l)}: $it", style = MaterialTheme.typography.bodySmall) } }
            JobsList(app, id, entry)
            WriteGuard(app) { enabled ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ writer.run { app.api.write("POST", "api/v1/connections/$id/sync") } }, enabled = enabled && state != "disabled") {
                        Text(stringResource(R.string.w_connections_syncNow))
                    }
                    OutlinedButton({ dialog = "signin" }, enabled = enabled) {
                        Text(stringResource(if (c.bool("has_secret") == true) R.string.w_connections_signInAgain else R.string.w_connections_signIn))
                    }
                    OutlinedButton({ dialog = "edit" }, enabled = enabled) { Text(stringResource(R.string.w_connections_edit)) }
                    OutlinedButton({ dialog = "actions" }, enabled = enabled) { Text(stringResource(R.string.w_jobs_actions)) }
                    OutlinedButton(
                        { writer.run { app.api.write("PATCH", "api/v1/connections/$id", """{"enabled":${state == "disabled"}}""") } },
                        enabled = enabled,
                    ) { Text(stringResource(if (state == "disabled") R.string.w_connections_enable else R.string.w_connections_disable)) }
                    OutlinedButton({ dialog = "clear" }, enabled = enabled) { Text(stringResource(R.string.w_connections_clearData)) }
                    OutlinedButton({ dialog = "remove" }, enabled = enabled) { Text(stringResource(R.string.w_connections_remove)) }
                }
            }
        }
    }
}

@Composable
private fun EditConnectionDialog(label: String, fields: List<Field>, config: JsonElement?, onDismiss: () -> Unit, onSave: (JsonObject) -> Unit) {
    var name by remember { mutableStateOf(label) }
    val values = remember { mutableStateMapOf<String, String>().apply { putAll(initialValues(fields, config)) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.w_connections_editTitle, label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.w_connections_name)) }, singleLine = true)
                SchemaForm(fields, values)
            }
        },
        confirmButton = {
            TextButton({
                onSave(buildJsonObject {
                    put("label", JsonPrimitive(name.trim()))
                    if (fields.isNotEmpty()) put("config", formJson(fields, values))
                })
            }, enabled = name.isNotBlank()) { Text(stringResource(R.string.w_connections_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.w_connections_cancel)) } },
    )
}

/** Pick a carrier, shop or the inbox; then kind, name and its settings (the web's add dialog). */
@Composable
private fun AddConnectionDialog(carriers: JsonElement?, inbox: JsonElement?, onDismiss: () -> Unit, onAdd: (JsonObject) -> Unit) {
    var provider by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    val values = remember { mutableStateMapOf<String, String>() }
    val secrets = remember { mutableStateMapOf<String, String>() }
    val isInbox = provider == "imap"
    val entry: JsonElement? = if (isInbox) inbox else provider?.let { carrierEntry(carriers, it) }
    val kinds = if (isInbox) listOf("mail") else entry.arr("connection_kinds").mapNotNull { (it as? JsonPrimitive)?.content }
    val fields = fieldsOf(entry.obj("config_schema"))
    val secretFields = fieldsOf(entry.obj("secret_schema"))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.w_connections_add)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (provider == null) {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.w_connections_pickerSearch)) }, singleLine = true)
                    val q = query.trim().lowercase()
                    val options = carriers.list().filter { c ->
                        q.isEmpty() || c.str("name").orEmpty().lowercase().contains(q) ||
                            c.arr("countries").any { (it as? JsonPrimitive)?.content?.lowercase() == q }
                    }
                    Text(stringResource(R.string.w_connections_pickerOther), style = MaterialTheme.typography.labelLarge)
                    Text(
                        stringResource(R.string.w_connections_inboxOption),
                        modifier = Modifier.fillMaxWidth().clickable {
                            provider = "imap"; kind = "mail"; name = ""
                            values.clear(); values.putAll(initialValues(fieldsOf(inbox.obj("config_schema")), null))
                            secrets.clear(); secrets.putAll(initialValues(fieldsOf(inbox.obj("secret_schema")), null))
                        }.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(stringResource(R.string.w_connections_pickerProviders), style = MaterialTheme.typography.labelLarge)
                    if (options.isEmpty()) Text(stringResource(R.string.w_connections_pickerNone))
                    options.forEach { c ->
                        val id = c.str("id") ?: return@forEach
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                provider = id
                                kind = c.arr("connection_kinds").firstOrNull()?.let { (it as? JsonPrimitive)?.content }
                                name = c.str("name").orEmpty()
                                values.clear(); values.putAll(initialValues(fieldsOf(c.obj("config_schema")), null))
                                secrets.clear(); secrets.putAll(initialValues(fieldsOf(c.obj("secret_schema")), null))
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CarrierTile(id, Modifier.size(32.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(c.str("name").orEmpty())
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isInbox) stringResource(R.string.w_connections_inboxOption) else LocalCarriers.current.name(provider.orEmpty()), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton({ provider = null }) { Text(stringResource(R.string.w_connections_change)) }
                    }
                    if (kinds.size > 1) {
                        Text(stringResource(R.string.w_connections_kind), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            kinds.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(connectionKindLabel(k)) }) }
                        }
                    }
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.w_connections_name)) }, singleLine = true)
                    SchemaForm(fields, values)
                    if (secretFields.isNotEmpty()) SchemaForm(secretFields, secrets)
                    Text(stringResource(R.string.w_connections_afterAdding), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    onAdd(buildJsonObject {
                        put("provider", JsonPrimitive(provider.orEmpty()))
                        put("kind", JsonPrimitive(kind.orEmpty()))
                        put("label", JsonPrimitive(name.trim()))
                        if (fields.isNotEmpty()) put("config", formJson(fields, values))
                        if (secretFields.isNotEmpty() && secrets.values.any { it.isNotEmpty() }) put("secret", formJson(secretFields, secrets))
                    })
                },
                enabled = provider != null && kind != null && name.isNotBlank(),
            ) { Text(stringResource(R.string.w_connections_addConnection)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.w_connections_cancel)) } },
    )
}

/** Jobs of one connection: state, progress, reason; cancel, resume, start over. */
@Composable
private fun JobsList(app: App, connectionId: String, entry: JsonElement?) {
    val jobs = rememberRemote(app, "jobs:$connectionId", "api/v1/jobs", mapOf("connection_id" to connectionId))
    val writer = rememberWriter(jobs.reload)
    val recent = jobs.data.list().take(3)
    recent.forEach { j ->
        val jid = j.str("id") ?: return@forEach
        val state = j.str("state")
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            val action = j.str("action").orEmpty()
            val actionName = entry.arr("actions").firstOrNull { it.str("id") == action }?.str("label") ?: readableId(action)
            Text("$actionName · ${jobStateLabel(state)}", style = MaterialTheme.typography.bodySmall)
            val done = j.obj("progress").num("done")
            val total = j.obj("progress").num("total")
            if (state == "running" && done != null && total != null && total > 0) LinearProgressIndicator({ (done / total).toFloat() }, Modifier.fillMaxWidth())
            j.str("summary")?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Row {
                if (state == "running" || state == "queued" || state == "paused") {
                    TextButton({ writer.run { app.api.write("POST", "api/v1/jobs/$jid/cancel") } }) { Text(stringResource(R.string.w_jobs_cancel)) }
                }
                if (state == "paused" || state == "partial" || state == "failed") {
                    TextButton({ writer.run { app.api.write("POST", "api/v1/jobs/$jid/resume") } }) { Text(stringResource(R.string.w_jobs_resume)) }
                    TextButton({ writer.run { app.api.write("POST", "api/v1/jobs/$jid/restart") } }) { Text(stringResource(R.string.w_jobs_restart)) }
                }
            }
        }
    }
}

@Composable
fun jobStateLabel(state: String?): String = stringResource(
    when (state) {
        "queued" -> R.string.w_jobs_state_queued
        "running" -> R.string.w_jobs_state_running
        "paused" -> R.string.w_jobs_state_paused
        "done" -> R.string.w_jobs_state_done
        "partial" -> R.string.w_jobs_state_partial
        "failed" -> R.string.w_jobs_state_failed
        else -> R.string.w_jobs_state_cancelled
    },
)

/** The connection's actions: tasks become jobs, links open in the browser. */
@Composable
private fun ActionsDialog(app: App, id: String, label: String, onDone: () -> Unit) {
    val actions = rememberRemote(app, "actions:$id", "api/v1/connections/$id/actions")
    val context = LocalContext.current
    var chosen by remember { mutableStateOf<JsonElement?>(null) }
    var confirm by remember { mutableStateOf("") }
    val values = remember { mutableStateMapOf<String, String>() }
    val writer = rememberWriter(onDone)
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("${stringResource(R.string.w_jobs_actions)}: $label") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val a = chosen
                if (a == null) {
                    actions.data.list().forEach { action ->
                        val available = action.bool("available") == true
                        Column(Modifier.fillMaxWidth().clickable(enabled = available) { chosen = action; values.clear(); values.putAll(initialValues(fieldsOf(action.obj("input_schema")), null)) }.padding(vertical = 6.dp)) {
                            Text(action.str("label").orEmpty(), color = if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                            action.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            action.str("cooldown_until")?.let { formatDateTime(it, ZoneId.systemDefault(), Locale.getDefault()) }?.let {
                                Text(stringResource(R.string.w_jobs_resumesAt, it), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else {
                    Text(a.str("label").orEmpty(), style = MaterialTheme.typography.titleSmall)
                    a.str("confirm")?.let { Text(it) }
                    SchemaForm(fieldsOf(a.obj("input_schema")), values)
                    if (a.bool("destructive") == true) {
                        Text(stringResource(R.string.w_jobs_confirmDestructive, label))
                        OutlinedTextField(confirm, { confirm = it }, singleLine = true)
                    }
                }
            }
        },
        confirmButton = {
            val a = chosen
            if (a != null) {
                TextButton(
                    {
                        val actionId = a.str("id").orEmpty()
                        val input = formJson(fieldsOf(a.obj("input_schema")), values)
                        writer.run {
                            val answer = app.api.write("POST", "api/v1/connections/$id/actions/$actionId", buildJsonObject { put("input", input) }.toString())
                            openUrl(context, answer.str("url"))
                        }
                    },
                    enabled = a.bool("destructive") != true || confirm == label,
                ) { Text(stringResource(R.string.w_jobs_startButton)) }
            }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.w_jobs_close)) } },
    )
}

@Composable
private fun ClearConnectionDialog(app: App, id: String, label: String, onDone: () -> Unit) {
    val counts = rememberRemote(app, "clear:$id", "api/v1/connections/$id/data")
    val writer = rememberWriter(onDone)
    val d = counts.data
    AlertDialog(
        onDismissRequest = onDone,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.w_connections_clearDataHint))
                Text(stringResource(R.string.clear_counts, label, d.int("parcels") ?: 0, d.int("orders") ?: 0, d.int("shared") ?: 0))
            }
        },
        confirmButton = { TextButton({ writer.run { app.api.write("POST", "api/v1/connections/$id/clear") } }) { Text(stringResource(R.string.w_connections_clearData)) } },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}
