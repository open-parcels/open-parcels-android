package app.openparcels

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.ZoneId
import java.util.Locale

private val EVENTS = listOf(
    "registered", "in_transit", "out_for_delivery", "at_pickup_point", "delivered", "delivery_time_changed",
    "returning", "problem", "refunded", "return_due", "sign_in_needed", "backup_failed",
)
private val LANGUAGES = listOf("en", "de", "es", "fr", "it", "nl", "pl")

@Composable
private fun eventLabel(e: String): String = stringResource(
    when (e) {
        "registered" -> R.string.w_consumers_event_registered
        "in_transit" -> R.string.w_consumers_event_in_transit
        "out_for_delivery" -> R.string.w_consumers_event_out_for_delivery
        "at_pickup_point" -> R.string.w_consumers_event_at_pickup_point
        "delivered" -> R.string.w_consumers_event_delivered
        "delivery_time_changed" -> R.string.w_consumers_event_delivery_time_changed
        "returning" -> R.string.w_consumers_event_returning
        "problem" -> R.string.w_consumers_event_problem
        "refunded" -> R.string.w_consumers_event_refunded
        "return_due" -> R.string.w_consumers_event_return_due
        "sign_in_needed" -> R.string.w_consumers_event_sign_in_needed
        else -> R.string.w_consumers_event_backup_failed
    },
)

/** Notifications: consumers with their rules (the web's ConsumersPage). */
@Composable
fun ConsumersTab(app: App) {
    val consumers = rememberRemote(app, "consumers", "api/v1/consumers")
    val available = rememberRemote(app, "consumers-available", "api/v1/consumers/available")
    val connections = rememberRemote(app, "connections", "api/v1/connections")
    var editing by remember { mutableStateOf<JsonElement?>(null) }
    var adding by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    val writer = rememberWriter(consumers.reload)
    testResult?.let { AlertDialog({ testResult = null }, { TextButton({ testResult = null }) { Text(stringResource(R.string.close)) } }, text = { Text(it) }) }
    if (adding || editing != null) {
        ConsumerDialog(available.data, connections.data, editing, { adding = false; editing = null }) { id, body ->
            adding = false
            editing = null
            writer.run { if (id == null) app.api.write("POST", "api/v1/consumers", body.toString()) else app.api.write("PATCH", "api/v1/consumers/$id", body.toString()) }
        }
    }
    val testOk = stringResource(R.string.w_consumers_testOk)
    val retryText = stringResource(R.string.w_consumers_testRetry, "%s")
    val failedText = stringResource(R.string.w_consumers_testFailed, "%s")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RemoteStatus(consumers)
        Text(stringResource(R.string.w_consumers_intro), style = MaterialTheme.typography.bodyMedium)
        WriteGuard(app) { enabled -> Button({ adding = true }, enabled = enabled) { Text(stringResource(R.string.w_consumers_add)) } }
        if (consumers.data.list().isEmpty()) Text(stringResource(R.string.w_consumers_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        consumers.data.list().forEach { c ->
            val id = c.str("id") ?: return@forEach
            var removing by remember { mutableStateOf(false) }
            if (removing) ConfirmDialog(stringResource(R.string.w_consumers_removeQuestion, c.str("label").orEmpty()), stringResource(R.string.w_consumers_remove), { removing = false }) {
                removing = false
                writer.run { app.api.write("DELETE", "api/v1/consumers/$id") }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.str("label").orEmpty(), style = MaterialTheme.typography.titleMedium)
                            Text(available.data.list().firstOrNull { it.str("id") == c.str("consumer") }?.str("name") ?: readableId(c.str("consumer").orEmpty()), style = MaterialTheme.typography.bodySmall)
                        }
                        WriteGuard(app, showNote = false) { enabled ->
                            Switch(c.bool("enabled") == true, { on -> writer.run { app.api.write("PATCH", "api/v1/consumers/$id", """{"enabled":$on}""") } }, enabled = enabled)
                        }
                    }
                    val zone = ZoneId.systemDefault()
                    val locale = Locale.getDefault()
                    Text(
                        when {
                            c.str("last_error") != null -> stringResource(R.string.w_consumers_lastError, c.str("last_error").orEmpty())
                            c.str("last_ok_at") != null -> stringResource(R.string.w_consumers_lastOk, formatDateTime(c.str("last_ok_at"), zone, locale).orEmpty())
                            else -> stringResource(R.string.w_consumers_never)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    WriteGuard(app) { enabled ->
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton({
                                writer.run {
                                    val r = app.api.write("POST", "api/v1/consumers/$id/test")
                                    testResult = when {
                                        r.bool("ok") == true -> testOk
                                        r.bool("retry") == true -> retryText.format(r.str("message").orEmpty())
                                        else -> failedText.format(r.str("message").orEmpty())
                                    }
                                }
                            }, enabled = enabled) { Text(stringResource(R.string.w_consumers_test)) }
                            OutlinedButton({ editing = c }, enabled = enabled) { Text(stringResource(R.string.w_consumers_edit)) }
                            OutlinedButton({ removing = true }, enabled = enabled) { Text(stringResource(R.string.w_consumers_remove)) }
                        }
                    }
                }
            }
        }
    }
}

private fun strings(e: JsonElement?): List<String> = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()

@Composable
private fun ConsumerDialog(available: JsonElement?, connections: JsonElement?, current: JsonElement?, onDismiss: () -> Unit, onSave: (String?, JsonObject) -> Unit) {
    var kind by remember { mutableStateOf(current?.str("consumer")) }
    val entry = available.list().firstOrNull { it.str("id") == kind }
    val fields = fieldsOf(entry.obj("config_schema"))
    val secretFields = fieldsOf(entry.obj("secret_schema"))
    var label by remember { mutableStateOf(current?.str("label").orEmpty()) }
    val values = remember(kind) { mutableStateMapOf<String, String>().apply { putAll(initialValues(fields, current.obj("config"))) } }
    val secrets = remember(kind) { mutableStateMapOf<String, String>() }
    val rules = current.obj("rules")
    val events = remember { mutableStateListOf<String>().apply { addAll(strings(rules?.get("events")).ifEmpty { listOf("out_for_delivery", "delivered", "problem") }) } }
    val directions = remember { mutableStateListOf<String>().apply { addAll(strings(rules?.get("directions")).ifEmpty { listOf("receiving") }) } }
    val chosenConnections = remember { mutableStateListOf<String>().apply { addAll(strings(rules?.get("connections"))) } }
    var digest by remember { mutableStateOf(rules.str("digest") ?: "immediately") }
    var language by remember { mutableStateOf(rules.str("language") ?: if (Locale.getDefault().language == "de") "de" else "en") }
    var quietFrom by remember { mutableStateOf(rules.obj("quiet_hours").str("from").orEmpty()) }
    var quietTo by remember { mutableStateOf(rules.obj("quiet_hours").str("to").orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (current == null) stringResource(R.string.w_consumers_add) else stringResource(R.string.w_consumers_editTitle, label)) },
        text = {
            Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (kind == null) {
                    Text(stringResource(R.string.w_consumers_pickerHeading), style = MaterialTheme.typography.labelLarge)
                    available.list().forEach { a ->
                        Column(Modifier.fillMaxWidth().clickable { kind = a.str("id"); label = a.str("name").orEmpty() }.padding(vertical = 6.dp)) {
                            Text(a.str("name").orEmpty(), color = MaterialTheme.colorScheme.primary)
                            a.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    return@Column
                }
                OutlinedTextField(label, { label = it }, label = { Text(stringResource(R.string.w_consumers_name)) }, singleLine = true)
                Text(stringResource(R.string.w_consumers_settings), style = MaterialTheme.typography.labelLarge)
                SchemaForm(fields, values)
                if (secretFields.isNotEmpty()) {
                    Text(stringResource(R.string.w_consumers_secretTitle), style = MaterialTheme.typography.labelLarge)
                    if (current?.bool("has_secret") == true) Text(stringResource(R.string.w_consumers_secretKeep), style = MaterialTheme.typography.bodySmall)
                    SchemaForm(secretFields, secrets)
                }
                Text(stringResource(R.string.w_consumers_rules), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.w_consumers_events), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EVENTS.forEach { e -> FilterChip(e in events, { if (e in events) events.remove(e) else events.add(e) }, { Text(eventLabel(e)) }) }
                }
                Text(stringResource(R.string.w_consumers_directions), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("receiving" to R.string.w_consumers_receiving, "sending" to R.string.w_consumers_sending).forEach { (d, l) ->
                        FilterChip(d in directions, { if (d in directions) directions.remove(d) else directions.add(d) }, { Text(stringResource(l)) })
                    }
                }
                Text(stringResource(R.string.w_consumers_connections), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(chosenConnections.isEmpty(), { chosenConnections.clear() }, { Text(stringResource(R.string.w_consumers_allConnections)) })
                    connections.list().forEach { c ->
                        val cid = c.str("id") ?: return@forEach
                        FilterChip(cid in chosenConnections, { if (cid in chosenConnections) chosenConnections.remove(cid) else chosenConnections.add(cid) }, { Text(c.str("label").orEmpty()) })
                    }
                }
                Text(stringResource(R.string.w_consumers_digest), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("immediately" to R.string.w_consumers_digests_immediately, "hourly" to R.string.w_consumers_digests_hourly, "daily" to R.string.w_consumers_digests_daily)
                        .forEach { (d, l) -> FilterChip(digest == d, { digest = d }, { Text(stringResource(l)) }) }
                }
                Text(stringResource(R.string.w_consumers_language), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LANGUAGES.forEach { l -> FilterChip(language == l, { language = l }, { Text(Locale.forLanguageTag(l).getDisplayLanguage(Locale.getDefault())) }) }
                }
                Text(stringResource(R.string.w_consumers_quietHours), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(quietFrom, { quietFrom = it }, label = { Text(stringResource(R.string.w_consumers_quietFrom)) }, placeholder = { Text("22:00") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(quietTo, { quietTo = it }, label = { Text(stringResource(R.string.w_consumers_quietTo)) }, placeholder = { Text("07:00") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Text(stringResource(R.string.w_consumers_quietHint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            if (kind != null) {
                TextButton({
                    onSave(current?.str("id"), buildJsonObject {
                        if (current == null) put("consumer", JsonPrimitive(kind))
                        put("label", JsonPrimitive(label.trim()))
                        put("config", formJson(fields, values))
                        if (secretFields.isNotEmpty() && secrets.values.any { it.isNotEmpty() }) put("secret", formJson(secretFields, secrets))
                        put("rules", buildJsonObject {
                            put("events", JsonArray(events.map { JsonPrimitive(it) }))
                            put("directions", JsonArray(directions.map { JsonPrimitive(it) }))
                            put("connections", JsonArray(chosenConnections.map { JsonPrimitive(it) }))
                            put("quiet_hours", if (quietFrom.isNotBlank() && quietTo.isNotBlank()) buildJsonObject {
                                put("from", JsonPrimitive(quietFrom.trim())); put("to", JsonPrimitive(quietTo.trim()))
                            } else JsonNull)
                            put("digest", JsonPrimitive(digest))
                            put("language", JsonPrimitive(language))
                        })
                    })
                }, enabled = label.isNotBlank()) { Text(stringResource(if (current == null) R.string.w_consumers_addButton else R.string.w_consumers_save)) }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.w_consumers_cancel)) } },
    )
}
