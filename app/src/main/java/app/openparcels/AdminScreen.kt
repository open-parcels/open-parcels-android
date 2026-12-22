package app.openparcels

import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

private const val MIN_PASSWORD = 10

/** The web's Admin page: settings, status and API tokens. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(app: App) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.string.w_shell_nav_settings, R.string.w_shell_nav_status, R.string.w_shell_nav_tokens)
    Column(Modifier.fillMaxSize()) {
        PageTitle(stringResource(R.string.w_shell_nav_admin))
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
            tabs.forEachIndexed { i, l -> Tab(tab == i, { tab = i }, text = { Text(stringResource(l)) }) }
        }
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (tab) {
                    0 -> {
                        HomeSection(app)
                        LabelSection(app)
                        LookupSection(app)
                        SecuritySection(app)
                        ServerSettingsSection(app)
                        DataSection(app)
                        BackupsSection(app)
                        TailscaleSection(app)
                    }
                    1 -> StatusSection(app)
                    else -> TokensSection(app)
                }
            }
        }
    }
}

@Composable
private fun HomeSection(app: App) {
    val settings = rememberRemote(app, "settings", "api/v1/settings")
    val writer = rememberWriter { settings.reload(); app.repo.syncAllLater() }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JsonElement>?>(null) }
    val home = settings.data.obj("home")
    var postcode by remember(home) { mutableStateOf(home.str("postcode").orEmpty()) }
    var country by remember(home) { mutableStateOf(home.str("country").orEmpty()) }
    Section(stringResource(R.string.w_settings_home_title)) {
        RemoteStatus(settings)
        Text(stringResource(R.string.w_settings_home_intro), style = MaterialTheme.typography.bodySmall)
        Text(
            if (home == null) stringResource(R.string.w_settings_home_notSet)
            else stringResource(R.string.w_settings_home_saved, home.str("label") ?: "${home.num("latitude")}, ${home.num("longitude")}"),
        )
        WriteGuard(app) { enabled ->
            OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.w_settings_home_inputLabel)) },
                placeholder = { Text(stringResource(R.string.w_settings_home_placeholder)) }, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
            OutlinedButton({ writer.run { results = app.api.json("api/v1/geocode", mapOf("q" to query.trim())).list() } }, enabled = enabled && query.trim().length >= 2) {
                Text(stringResource(R.string.w_settings_home_find))
            }
            results?.let { list ->
                if (list.isEmpty()) Text(stringResource(R.string.w_settings_home_nothingFound))
                else Text(stringResource(R.string.w_settings_home_placesFound), style = MaterialTheme.typography.labelLarge)
                list.forEach { r ->
                    Text(r.str("label").orEmpty(), color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) {
                        results = null
                        writer.run {
                            app.api.write("PUT", "api/v1/settings/home", buildJsonObject {
                                put("latitude", JsonPrimitive(r.num("latitude"))); put("longitude", JsonPrimitive(r.num("longitude")))
                                r.str("label")?.let { put("label", JsonPrimitive(it)) }
                                r.str("postcode")?.let { put("postcode", JsonPrimitive(it)) }
                                r.str("country")?.let { put("country", JsonPrimitive(it)) }
                            }.toString())
                        }
                    }.padding(vertical = 6.dp))
                }
            }
            Text(stringResource(R.string.w_settings_home_attribution) + " " + stringResource(R.string.w_settings_home_osmContributors) + stringResource(R.string.w_settings_home_license), style = MaterialTheme.typography.labelSmall)
            if (home != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(postcode, { postcode = it }, label = { Text(stringResource(R.string.w_settings_home_postcode)) }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f))
                    OutlinedTextField(country, { country = it.uppercase().take(2) }, label = { Text(stringResource(R.string.w_settings_home_country)) }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f))
                }
                Text(stringResource(R.string.w_settings_home_postcodeHelp), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({
                        writer.run {
                            app.api.write("PUT", "api/v1/settings/home", buildJsonObject {
                                put("latitude", JsonPrimitive(home.num("latitude"))); put("longitude", JsonPrimitive(home.num("longitude")))
                                home.str("label")?.let { put("label", JsonPrimitive(it)) }
                                put("postcode", if (postcode.isBlank()) JsonNull else JsonPrimitive(postcode.trim()))
                                put("country", if (country.isBlank()) JsonNull else JsonPrimitive(country.trim()))
                            }.toString())
                        }
                    }, enabled = enabled) { Text(stringResource(R.string.w_settings_home_savePostcode)) }
                    OutlinedButton({ writer.run { app.api.write("DELETE", "api/v1/settings/home") } }, enabled = enabled) { Text(stringResource(R.string.w_settings_home_remove)) }
                }
            }
        }
    }
}

@Composable
private fun LabelSection(app: App) {
    val settings = rememberRemote(app, "settings", "api/v1/settings")
    val writer = rememberWriter { settings.reload(); app.repo.syncAllLater() }
    val current = settings.data.str("parcel_label") ?: "tracking_number"
    Section(stringResource(R.string.w_settings_label_title)) {
        RemoteStatus(settings)
        Text(stringResource(R.string.w_settings_label_intro), style = MaterialTheme.typography.bodySmall)
        WriteGuard(app) { enabled ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("tracking_number" to R.string.w_settings_label_trackingNumber, "items" to R.string.w_settings_label_items).forEach { (v, l) ->
                    FilterChip(current == v, { writer.run { app.api.write("PUT", "api/v1/settings/parcel-label", """{"parcel_label":"$v"}""") } }, { Text(stringResource(l)) }, enabled = enabled)
                }
            }
        }
    }
}

/** The order of lookup services (`lookup_order`): the first one's answer counts most. */
@Composable
private fun LookupSection(app: App) {
    val settings = rememberRemote(app, "settings", "api/v1/settings")
    val writer = rememberWriter { settings.reload(); app.repo.syncAllLater() }
    val services = settings.data.arr("lookup_services").map { (it.str("id") ?: "") to (it.str("name") ?: "") }
    Section(stringResource(R.string.w_settings_lookups_title)) {
        RemoteStatus(settings)
        Text(stringResource(R.string.w_settings_lookups_intro), style = MaterialTheme.typography.bodySmall)
        if (services.isEmpty()) {
            Text(stringResource(R.string.w_settings_lookups_none), style = MaterialTheme.typography.bodySmall)
        }
        WriteGuard(app) { enabled ->
            fun move(index: Int, by: Int) {
                val ids = services.map { it.first }.toMutableList()
                ids.add(index + by, ids.removeAt(index))
                val body = buildJsonObject { put("lookup_order", JsonArray(ids.map { JsonPrimitive(it) })) }
                writer.run { app.api.write("PUT", "api/v1/settings/lookup-order", body.toString()) }
            }
            Column {
                services.forEachIndexed { index, (_, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}. $name", Modifier.weight(1f))
                        IconButton({ move(index, -1) }, enabled = enabled && index > 0) {
                            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.w_settings_lookups_up, name))
                        }
                        IconButton({ move(index, 1) }, enabled = enabled && index < services.lastIndex) {
                            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.w_settings_lookups_down, name))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordPair(enabled: Boolean, newLabel: Int, repeatLabel: Int, button: Int, onSave: (String) -> Unit) {
    var next by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val tooShort = next.isNotEmpty() && next.length < MIN_PASSWORD
    val mismatch = repeat.isNotEmpty() && next != repeat
    OutlinedTextField(next, { next = it }, label = { Text(stringResource(newLabel)) }, singleLine = true, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(repeat, { repeat = it }, label = { Text(stringResource(repeatLabel)) }, singleLine = true, enabled = enabled,
        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    if (tooShort) Text(stringResource(R.string.w_settings_security_tooShort, MIN_PASSWORD.toString()), color = MaterialTheme.colorScheme.error)
    if (mismatch) Text(stringResource(R.string.w_settings_security_mismatch), color = MaterialTheme.colorScheme.error)
    OutlinedButton({ onSave(next); next = ""; repeat = "" }, enabled = enabled && next.length >= MIN_PASSWORD && next == repeat) { Text(stringResource(button)) }
}

@Composable
private fun SecuritySection(app: App) {
    val config = rememberRemote(app, "settings-config", "api/v1/settings/config")
    val writer = rememberWriter { config.reload() }
    var current by remember { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }
    if (confirmReset) ConfirmDialog(stringResource(R.string.w_settings_security_adminResetConfirm), stringResource(R.string.w_settings_security_resetToEnvironment), { confirmReset = false }) {
        confirmReset = false
        writer.run { app.api.write("DELETE", "api/v1/admin-password") }
    }
    val reader = config.data.list().firstOrNull { it.str("key") == "OPENPARCELS_PASSWORD" }
    Section(stringResource(R.string.w_settings_security_title)) {
        RemoteStatus(config)
        Text(stringResource(R.string.w_settings_security_adminTitle), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.w_settings_security_adminIntro) + stringResource(R.string.w_settings_security_adminSignsOut), style = MaterialTheme.typography.bodySmall)
        WriteGuard(app) { enabled ->
            OutlinedTextField(current, { current = it }, label = { Text(stringResource(R.string.w_settings_security_current)) }, singleLine = true, enabled = enabled,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            PasswordPair(enabled, R.string.w_settings_security_newAdmin, R.string.w_settings_security_repeatNew, R.string.w_settings_security_changeAdmin) { next ->
                writer.run {
                    app.api.write("PUT", "api/v1/admin-password", buildJsonObject { put("current", JsonPrimitive(current)); put("next", JsonPrimitive(next)) }.toString())
                    current = ""
                }
            }
            TextButton({ confirmReset = true }, enabled = enabled) { Text(stringResource(R.string.w_settings_security_resetToEnvironment)) }
            HorizontalDivider()
            Text(stringResource(R.string.w_settings_security_readerTitle), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (reader?.bool("set") == true) R.string.w_settings_security_readerSet else R.string.w_settings_security_readerUnset) + " " +
                    stringResource(R.string.w_settings_security_readerSignsOut),
                style = MaterialTheme.typography.bodySmall,
            )
            PasswordPair(enabled, R.string.w_settings_security_newReader, R.string.w_settings_security_repeatReader, R.string.w_settings_security_set) { next ->
                writer.run { app.api.write("PATCH", "api/v1/settings/config", buildJsonObject { put("OPENPARCELS_PASSWORD", JsonPrimitive(next)) }.toString()) }
            }
            if (reader?.str("source") == "override") {
                TextButton({ writer.run { app.api.write("DELETE", "api/v1/settings/config/OPENPARCELS_PASSWORD") } }, enabled = enabled) {
                    Text(stringResource(R.string.w_settings_security_reset))
                }
            }
        }
    }
}

@Composable
private fun sourceLabel(source: String?): String = stringResource(
    when (source) {
        "env" -> R.string.w_settings_server_sources_env
        "ha_app" -> R.string.w_settings_server_sources_ha_app
        "override" -> R.string.w_settings_server_sources_override
        else -> R.string.w_settings_server_sources_default
    },
)

@Composable
private fun applyLabel(apply: String?): String = stringResource(
    when (apply) {
        "live" -> R.string.w_settings_server_apply_live
        "restart" -> R.string.w_settings_server_apply_restart
        else -> R.string.w_settings_server_apply_env
    },
)

/** Every server setting the API exposes: value, source and how a change applies; edit or reset. */
@Composable
private fun ServerSettingsSection(app: App) {
    val config = rememberRemote(app, "settings-config", "api/v1/settings/config")
    val writer = rememberWriter { config.reload() }
    val drafts = remember { mutableStateMapOf<String, String>() }
    Section(stringResource(R.string.w_settings_serverSettings)) {
        RemoteStatus(config)
        config.data.list().groupBy { it.str("group").orEmpty() }.forEach { (group, entries) ->
            Text(settingGroupLabel(group), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            entries.forEach { e ->
                val key = e.str("key") ?: return@forEach
                if (key == "OPENPARCELS_PASSWORD") return@forEach
                val kind = e.str("kind")
                val secret = e.bool("secret") == true
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                    e.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    val shown = when {
                        secret -> stringResource(if (e.bool("set") == true) R.string.w_settings_server_secretSet else R.string.w_settings_server_secretNotSet)
                        else -> e.text("value") ?: stringResource(R.string.w_settings_server_unset)
                    }
                    Text(
                        "${stringResource(R.string.w_settings_server_current)}: $shown · ${sourceLabel(e.str("source"))} · ${applyLabel(e.str("apply"))}" +
                            if (e.bool("pending_restart") == true) " · " + stringResource(R.string.w_settings_server_pendingRestart) else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (e.str("apply") != "env") {
                        WriteGuard(app) { enabled ->
                            val save: (JsonPrimitive) -> Unit = { v -> writer.run { app.api.write("PATCH", "api/v1/settings/config", buildJsonObject { put(key, v) }.toString()) } }
                            val choices = e.arr("choices").mapNotNull { (it as? JsonPrimitive)?.content }
                            when {
                                kind == "boolean" -> Switch((e.obj("value") == null) && e.bool("value") == true, { save(JsonPrimitive(it)) }, enabled = enabled)
                                choices.isNotEmpty() -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    choices.forEach { c -> FilterChip(e.text("value") == c, { save(JsonPrimitive(c)) }, { Text(c) }, enabled = enabled) }
                                }
                                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        drafts[key] ?: if (secret) "" else e.text("value").orEmpty(), { drafts[key] = it },
                                        placeholder = { if (secret && e.bool("set") == true) Text(stringResource(R.string.w_settings_server_setTypeToReplace)) },
                                        singleLine = true, enabled = enabled, modifier = Modifier.weight(1f),
                                        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                                    )
                                    TextButton({
                                        val raw = drafts.remove(key) ?: return@TextButton
                                        save(if (kind == "number") JsonPrimitive(raw.toDoubleOrNull() ?: 0.0) else JsonPrimitive(raw))
                                    }, enabled = enabled && drafts[key] != null) { Text(stringResource(R.string.w_settings_server_save)) }
                                }
                            }
                            if (e.str("source") == "override") {
                                TextButton({ writer.run { app.api.write("DELETE", "api/v1/settings/config/$key") } }, enabled = enabled) { Text(stringResource(R.string.w_settings_server_reset)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

fun bytes(n: Long?): String {
    val v = (n ?: 0L).toDouble()
    return when {
        v >= 1e9 -> String.format(Locale.getDefault(), "%.1f GB", v / 1e9)
        v >= 1e6 -> String.format(Locale.getDefault(), "%.1f MB", v / 1e6)
        v >= 1e3 -> String.format(Locale.getDefault(), "%.0f kB", v / 1e3)
        else -> "${v.toInt()} B"
    }
}

@Composable
private fun DataSection(app: App) {
    val data = rememberRemote(app, "data", "api/v1/data")
    val writer = rememberWriter { data.reload(); app.repo.syncAllLater() }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var olderThan by remember { mutableStateOf("") }
    var everything by remember { mutableStateOf("") }
    confirm?.let { (text, body) ->
        ConfirmDialog(text, stringResource(R.string.w_settings_data_delete), { confirm = null }) {
            confirm = null
            writer.run { app.api.write("POST", "api/v1/data/clear", body) }
        }
    }
    val d = data.data
    Section(stringResource(R.string.w_settings_data_title)) {
        RemoteStatus(data)
        Text(stringResource(R.string.w_settings_data_intro), style = MaterialTheme.typography.bodySmall)
        listOf(
            R.string.w_settings_data_database to bytes(d.long("database_bytes")),
            R.string.w_settings_data_parcels to (d.int("parcels") ?: 0).toString(),
            R.string.w_settings_data_archivedParcels to (d.int("archived_parcels") ?: 0).toString(),
            R.string.w_settings_data_orders to (d.int("orders") ?: 0).toString(),
            R.string.w_settings_data_events to (d.int("scans") ?: 0).toString(),
            R.string.w_settings_data_rawPayloads to (d.int("raw_payloads") ?: 0).toString(),
            R.string.w_settings_data_eventLog to (d.int("events") ?: 0).toString(),
            R.string.w_settings_data_caches_images to bytes(d.obj("cache_bytes").long("images")),
            R.string.w_settings_data_caches_tiles to bytes(d.obj("cache_bytes").long("tiles")),
            R.string.w_settings_data_caches_collages to bytes(d.obj("cache_bytes").long("collages")),
        ).forEach { (l, v) -> Row { Text(stringResource(l), Modifier.weight(1f)); Text(v) } }
        WriteGuard(app) { enabled ->
            val archivedEvents = stringResource(R.string.w_settings_data_confirmArchivedEvents)
            val raw = stringResource(R.string.w_settings_data_confirmRaw)
            val cacheTexts = mapOf(
                "images" to stringResource(R.string.w_settings_data_confirmCache_images),
                "tiles" to stringResource(R.string.w_settings_data_confirmCache_tiles),
                "collages" to stringResource(R.string.w_settings_data_confirmCache_collages),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({ confirm = archivedEvents to """{"what":"archived_scans"}""" }, enabled = enabled) { Text(stringResource(R.string.w_settings_data_deleteArchivedEvents)) }
                OutlinedButton({ confirm = raw to """{"what":"raw_payloads"}""" }, enabled = enabled) { Text(stringResource(R.string.w_settings_data_clear) + " · " + stringResource(R.string.w_settings_data_rawPayloads)) }
                cacheTexts.forEach { (cache, text) ->
                    OutlinedButton({ confirm = text to """{"what":"cache","cache":"$cache"}""" }, enabled = enabled) { Text(stringResource(R.string.w_settings_data_clear) + " · " + readableId(cache)) }
                }
            }
            Text(stringResource(R.string.w_settings_data_olderThan), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(olderThan, { olderThan = it }, placeholder = { Text("2025-01-01") }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f))
                val older = stringResource(R.string.w_settings_data_confirmOlder)
                TextButton({
                    val day = parseDay(olderThan.trim(), ZoneId.systemDefault()) ?: return@TextButton
                    confirm = older to """{"what":"older_than","before":"$day"}"""
                }, enabled = enabled) { Text(stringResource(R.string.w_settings_data_deleteOlder)) }
            }
            Text(stringResource(R.string.w_settings_data_confirmEverything), style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(everything, { everything = it }, placeholder = { Text("DELETE") }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f))
                TextButton({
                    writer.run { app.api.write("POST", "api/v1/data/clear", buildJsonObject { put("what", JsonPrimitive("everything")); put("confirm", JsonPrimitive(everything)) }.toString()) }
                }, enabled = enabled && everything.isNotBlank()) { Text(stringResource(R.string.w_settings_data_deleteEverything)) }
            }
        }
    }
}

@Composable
private fun BackupsSection(app: App) {
    val backups = rememberRemote(app, "backups", "api/v1/data/backups")
    val writer = rememberWriter { backups.reload() }
    val b = backups.data
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    Section(stringResource(R.string.w_settings_backups_title)) {
        RemoteStatus(backups)
        if ((b.int("interval_hours") ?: 0) == 0) Text(stringResource(R.string.w_settings_backups_off))
        b.str("directory")?.let { Text(stringResource(R.string.w_settings_backups_keptIn, (b.int("keep") ?: 0).toString()) + " $it" + stringResource(R.string.w_settings_backups_keyNote), style = MaterialTheme.typography.bodySmall) }
        val last = b.obj("last")
        if (last == null) Text(stringResource(R.string.w_settings_backups_none))
        else Text(
            stringResource(if (last.bool("ok") == true) R.string.w_settings_backups_lastOk else R.string.w_settings_backups_lastFailed) +
                " · " + formatDateTime(last.str("at"), zone, locale).orEmpty(),
        )
        b.arr("files").take(5).forEach { f -> Text("${f.str("name")} · ${bytes(f.long("bytes"))}", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        WriteGuard(app) { enabled ->
            OutlinedButton({ writer.run { app.api.write("POST", "api/v1/data/backups") } }, enabled = enabled) { Text(stringResource(R.string.w_settings_backups_backUpNow)) }
        }
    }
}

@Composable
private fun TailscaleSection(app: App) {
    val ts = rememberRemote(app, "tailscale", "api/v1/tailscale")
    val writer = rememberWriter { ts.reload() }
    val context = LocalContext.current
    val t = ts.data
    var authKey by remember { mutableStateOf("") }
    val s = t.obj("settings")
    val routes = remember(s) { mutableStateListOf<String>() }
    Section(stringResource(R.string.w_settings_tailscale_title)) {
        RemoteStatus(ts)
        Text(stringResource(R.string.w_settings_tailscale_intro), style = MaterialTheme.typography.bodySmall)
        if (t.bool("available") == false) {
            Text(stringResource(R.string.w_settings_tailscale_notSetUp), style = MaterialTheme.typography.bodySmall)
            return@Section
        }
        t.str("error")?.let { Text(stringResource(R.string.w_settings_tailscale_unreachable, it), color = MaterialTheme.colorScheme.error) }
        val status = t.obj("status")
        listOf(
            R.string.w_settings_tailscale_status to status.str("backend_state")?.let { tailscaleState(it) },
            R.string.w_settings_tailscale_tailnet to status.str("tailnet"),
            R.string.w_settings_tailscale_name to (status.str("dns_name") ?: status.str("hostname")),
            R.string.w_settings_tailscale_addresses to status.arr("ips").mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(", ").ifEmpty { null },
            R.string.w_settings_tailscale_published to t.str("published"),
        ).forEach { (l, v) -> if (v != null) Row { Text(stringResource(l), Modifier.weight(1f)); Text(v) } }
        status.arr("health").forEach { Text((it as? JsonPrimitive)?.content.orEmpty(), style = MaterialTheme.typography.bodySmall) }
        WriteGuard(app) { enabled ->
            val patch: (String, JsonElement) -> Unit = { k, v -> writer.run { app.api.write("PATCH", "api/v1/tailscale", buildJsonObject { put(k, v) }.toString()) } }
            listOf(
                "enabled" to R.string.w_settings_tailscale_enabled,
                "serve_http" to R.string.w_settings_tailscale_serveHttp,
                "ssh" to R.string.w_settings_tailscale_ssh,
                "accept_routes" to R.string.w_settings_tailscale_acceptRoutes,
                "advertise_exit_node" to R.string.w_settings_tailscale_advertiseExitNode,
            ).forEach { (k, l) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(l), Modifier.weight(1f))
                    Switch(s.bool(k) == true, { patch(k, JsonPrimitive(it)) }, enabled = enabled)
                }
            }
            Text(stringResource(R.string.w_settings_tailscale_publish), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("off" to R.string.w_settings_tailscale_publishOff, "tailnet" to R.string.w_settings_tailscale_publishTailnet, "public" to R.string.w_settings_tailscale_publishPublic)
                    .forEach { (v, l) -> FilterChip(s.str("publish") == v, { patch("publish", JsonPrimitive(v)) }, { Text(stringResource(l)) }, enabled = enabled) }
            }
            if (s.str("publish") == "public") Text(stringResource(R.string.w_settings_tailscale_publicWarning), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.w_settings_tailscale_exitNode), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(s.str("exit_node").isNullOrEmpty(), { patch("exit_node", JsonPrimitive("")) }, { Text(stringResource(R.string.w_settings_tailscale_exitNodeNone)) }, enabled = enabled)
                status.arr("exit_nodes").forEach { n ->
                    val name = n.str("name") ?: n.str("ip").orEmpty()
                    FilterChip(n.bool("active") == true, { patch("exit_node", JsonPrimitive(n.str("ip").orEmpty())) },
                        { Text(if (n.bool("online") == true) name else stringResource(R.string.w_settings_tailscale_exitNodeOffline, name)) }, enabled = enabled)
                }
            }
            if (routes.isEmpty()) routes.addAll(s.arr("advertise_routes").mapNotNull { (it as? JsonPrimitive)?.content })
            var routesText by remember(s) { mutableStateOf(routes.joinToString("\n")) }
            OutlinedTextField(routesText, { routesText = it }, label = { Text(stringResource(R.string.w_settings_tailscale_advertiseRoutes)) }, minLines = 2, enabled = enabled, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.w_settings_tailscale_advertiseRoutesHelp), style = MaterialTheme.typography.bodySmall)
            TextButton({ patch("advertise_routes", JsonArray(routesText.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) })) }, enabled = enabled) {
                Text(stringResource(R.string.w_settings_tailscale_save))
            }
            HorizontalDivider()
            Text(stringResource(R.string.w_settings_tailscale_signInTitle), style = MaterialTheme.typography.titleSmall)
            if (t.bool("auth_key_in_env") == true) Text(stringResource(R.string.w_settings_tailscale_authKeyInEnv), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(authKey, { authKey = it }, label = { Text(stringResource(R.string.w_settings_tailscale_authKey)) }, singleLine = true, enabled = enabled,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.w_settings_tailscale_authKeyHelp), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({
                    val key = authKey.trim()
                    authKey = ""
                    writer.run {
                        val r = app.api.write("POST", "api/v1/tailscale/sign-in", buildJsonObject { put("auth_key", if (key.isEmpty()) JsonNull else JsonPrimitive(key)) }.toString())
                        openUrl(context, r.str("login_url"))
                    }
                }, enabled = enabled) { Text(stringResource(if (authKey.isBlank()) R.string.w_settings_tailscale_getLink else R.string.w_settings_tailscale_signInWithKey)) }
                status.str("auth_url")?.let { url ->
                    OutlinedButton({ openUrl(context, url) }) { Text(stringResource(R.string.w_settings_tailscale_openLink)) }
                }
                OutlinedButton({ writer.run { app.api.write("POST", "api/v1/tailscale/sign-out") } }, enabled = enabled) { Text(stringResource(R.string.w_settings_tailscale_signOut)) }
                OutlinedButton({ writer.run { app.api.write("DELETE", "api/v1/tailscale/settings") } }, enabled = enabled) { Text(stringResource(R.string.w_settings_tailscale_reset)) }
            }
        }
    }
}

@Composable
private fun checkState(state: String?): String = stringResource(
    when (state) {
        "ok" -> R.string.w_admin_status_states_ok
        "degraded" -> R.string.w_admin_status_states_degraded
        else -> R.string.w_admin_status_states_unavailable
    },
)

private fun checkColour(state: String?) = when (state) {
    "ok" -> "delivered"
    "degraded" -> "out_for_delivery"
    else -> "problem"
}

/** Every check, connection, inbox, the scheduler, live stream, backups and consumers; diagnostics. */
@Composable
private fun StatusSection(app: App) {
    val status = rememberRemote(app, "status", "api/v1/status")
    val s = status.data
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    var diagnostics by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    diagnostics?.let { text ->
        AlertDialog(
            onDismissRequest = { diagnostics = null },
            title = { Text(stringResource(R.string.w_admin_status_diagnostics)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) } },
            confirmButton = {
                TextButton({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("diagnostics", text))) } }) { Text(stringResource(R.string.copy)) }
            },
            dismissButton = { TextButton({ diagnostics = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    Section(stringResource(R.string.w_admin_status_service)) {
        RemoteStatus(status)
        // Until the status arrives (or when it failed): only the loading line or the retry, not
        // checks drawn from nothing as "Unavailable".
        if (s == null) return@Section
        StatusChip(parcelLook(checkColour(s.str("status"))), labelText = checkState(s.str("status")))
        Text(stringResource(R.string.w_admin_status_version, s.str("version").orEmpty(), s.str("commit").orEmpty().take(7), formatDateTime(s.str("started_at"), zone, locale).orEmpty()), style = MaterialTheme.typography.bodySmall)
        s.obj("database").str("error")?.let { Text(databaseError(it), color = MaterialTheme.colorScheme.error) }
        listOf(
            "database" to R.string.w_admin_status_checks_database, "connections" to R.string.w_admin_status_checks_connections,
            "inboxes" to R.string.w_admin_status_checks_inboxes, "scheduler" to R.string.w_admin_status_checks_scheduler,
            "event_stream" to R.string.w_admin_status_checks_event_stream, "backups" to R.string.w_admin_status_checks_backups,
            "consumers" to R.string.w_admin_status_checks_consumers,
            "official_set" to R.string.w_admin_status_checks_official_set,
        ).forEach { (k, l) ->
            val state = s.obj("checks").str(k)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(l), Modifier.weight(1f))
                StatusChip(parcelLook(checkColour(state)), labelText = checkState(state))
            }
        }
    }
    if (s != null) Section(stringResource(R.string.w_admin_status_checks_connections)) {
        val list = s.arr("connections") + s.arr("inboxes")
        if (list.isEmpty()) Text(stringResource(R.string.w_admin_status_noneYet))
        list.forEach { c ->
            Text(
                stringResource(
                    R.string.w_admin_status_connectionLine, c.str("label").orEmpty(),
                    formatDateTime(c.str("last_run_at"), zone, locale) ?: "—", formatDateTime(c.str("last_ok_at"), zone, locale) ?: "—",
                ) + (c.str("backoff_until")?.let { stringResource(R.string.w_admin_status_pausedUntil, formatDateTime(it, zone, locale).orEmpty()) } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            Text("${connectionStateLabel(c.str("state"))}${stateReasonText(c.str("state_reason"))?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (c.str("kind") == "mail") {
                Text(
                    if (c.bool("connected") == true) stringResource(R.string.w_admin_status_watching)
                    else c.str("reconnect_at")?.let { stringResource(R.string.w_admin_status_reconnecting, formatDateTime(it, zone, locale).orEmpty()) }
                        ?: stringResource(R.string.w_admin_status_notConnected),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    if (s != null) Section(stringResource(R.string.w_admin_status_background)) {
        val sch = s.obj("scheduler")
        Text("${stringResource(R.string.w_admin_status_checks_scheduler)}: ${formatDateTime(sch.str("last_cycle_at"), zone, locale) ?: "—"} → ${formatDateTime(sch.str("next_run_at"), zone, locale) ?: "—"}", style = MaterialTheme.typography.bodySmall)
        if (sch.str("last_error") != null) Text(stringResource(R.string.w_admin_status_schedulerErrors_cycle_failed), color = MaterialTheme.colorScheme.error)
        val es = s.obj("event_stream")
        Text("${stringResource(R.string.w_admin_status_checks_event_stream)}: ${es.int("clients") ?: 0} · ${es.int("stored") ?: 0} · ${es.int("live_sessions") ?: 0}", style = MaterialTheme.typography.bodySmall)
        val bk = s.obj("backups")
        Text(
            stringResource(R.string.w_admin_status_checks_backups) + ": " +
                if (bk.bool("enabled") != true) stringResource(R.string.w_admin_status_backupsOff)
                else stringResource(R.string.w_admin_status_backupsNext, formatDateTime(bk.str("next_at"), zone, locale).orEmpty()),
            style = MaterialTheme.typography.bodySmall,
        )
        bk.str("last_error")?.let { Text(backupError(it), color = MaterialTheme.colorScheme.error) }
        s.arr("consumers").forEach { c ->
            Text("${c.str("label")}: ${c.int("pending") ?: 0} / ${c.int("failed") ?: 0}${c.str("last_error")?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodySmall)
        }
        s.obj("official_set")?.let { o ->
            val text = when (o.str("state")) {
                "ready" -> stringResource(R.string.w_admin_status_officialSet, o.str("version").orEmpty())
                "installing", "checking" -> stringResource(R.string.w_providers_officialSetInstalling)
                "unreachable" -> stringResource(R.string.w_providers_officialSetUnreachable)
                else -> null
            }
            if (text != null) Text("${stringResource(R.string.w_admin_status_checks_official_set)}: $text", style = MaterialTheme.typography.bodySmall)
            // Crashed too often: paused until then (AU-1-42).
            o.str("paused_until")?.let { until ->
                Text(stringResource(R.string.w_admin_status_officialPaused, formatDateTime(until, zone, locale).orEmpty()), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Section(stringResource(R.string.w_admin_status_diagnostics)) {
        Text(stringResource(R.string.w_admin_status_redacted), style = MaterialTheme.typography.bodySmall)
        val writer = rememberWriter {}
        WriteGuard(app) { enabled ->
            OutlinedButton({ writer.run { diagnostics = app.api.json("api/v1/diagnostics").toString().let { prettyJson(it) } } }, enabled = enabled) {
                Text(stringResource(R.string.w_admin_status_show))
            }
        }
    }
}

fun prettyJson(raw: String): String = runCatching {
    kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), ApiJson.parseToJsonElement(raw))
}.getOrDefault(raw)

@Composable
private fun databaseError(code: String): String = stringResource(
    when (code) {
        "busy" -> R.string.w_admin_databaseErrors_busy
        "corrupt" -> R.string.w_admin_databaseErrors_corrupt
        "no_space" -> R.string.w_admin_databaseErrors_no_space
        "read_only" -> R.string.w_admin_databaseErrors_read_only
        "cannot_open" -> R.string.w_admin_databaseErrors_cannot_open
        else -> R.string.w_admin_databaseErrors_failed
    },
)

@Composable
private fun backupError(code: String): String = stringResource(
    when (code) {
        "no_space" -> R.string.w_admin_backupErrors_no_space
        "permission_denied" -> R.string.w_admin_backupErrors_permission_denied
        "read_only" -> R.string.w_admin_backupErrors_read_only
        "not_a_folder" -> R.string.w_admin_backupErrors_not_a_folder
        else -> R.string.w_admin_backupErrors_failed
    },
)

/** API tokens (create once-shown, revoke) and token logins (log out). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TokensSection(app: App) {
    val tokens = rememberRemote(app, "tokens", "api/v1/tokens")
    val logins = rememberRemote(app, "logins", "api/v1/logins")
    val writer = rememberWriter { tokens.reload(); logins.reload() }
    var name by remember { mutableStateOf("") }
    val scopes = remember { mutableStateListOf("read") }
    // The day the token stops working (end of that day, local time); null: never (AU-5-10).
    var expires by remember { mutableStateOf<LocalDate?>(null) }
    var picking by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    confirm?.let { (text, path) -> ConfirmDialog(text, stringResource(R.string.w_admin_tokens_revoke), { confirm = null }) { confirm = null; writer.run { app.api.write("DELETE", path) } } }
    created?.let { token ->
        AlertDialog(
            onDismissRequest = { created = null },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.w_admin_tokens_copyNow) + " " + stringResource(R.string.w_admin_tokens_onlyOnce) + stringResource(R.string.w_admin_tokens_copyNowEnd))
                    Text(token, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = { TextButton({ scope.launch { clipboard.setClipEntry(ClipEntry(sensitiveClip("token", token))) } }) { Text(stringResource(R.string.w_admin_tokens_copy)) } },
            dismissButton = { TextButton({ created = null }) { Text(stringResource(R.string.w_admin_tokens_done)) } },
        )
    }
    Section(stringResource(R.string.w_admin_tokens_title)) {
        RemoteStatus(tokens)
        WriteGuard(app) { enabled ->
            Text(stringResource(R.string.w_admin_tokens_newToken), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.w_admin_tokens_name)) }, placeholder = { Text(stringResource(R.string.w_admin_tokens_nameHint)) },
                singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.w_admin_tokens_scopes), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Every token can read (as in the web): a token without `read` would list nothing.
                FilterChip(true, {}, { Text(stringResource(R.string.w_admin_tokens_scopeNames_read)) }, enabled = false)
                listOf("write" to R.string.w_admin_tokens_scopeNames_write, "admin" to R.string.w_admin_tokens_scopeNames_admin).forEach { (s, l) ->
                    FilterChip(s in scopes, { if (s in scopes) scopes.remove(s) else scopes.add(s) }, { Text(stringResource(l)) }, enabled = enabled)
                }
            }
            Text(stringResource(R.string.w_admin_tokens_readAlways), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.w_admin_tokens_tokenExpires), style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({ picking = true }, enabled = enabled) {
                    Text(expires?.let { formatDate(it.atStartOfDay(zone).toInstant().toString(), zone, locale) } ?: stringResource(R.string.w_admin_tokens_neverExpires))
                }
                if (expires != null) TextButton({ expires = null }, enabled = enabled) { Text(stringResource(R.string.w_admin_tokens_neverExpires)) }
            }
            Text(stringResource(R.string.w_admin_tokens_expiresHint), style = MaterialTheme.typography.bodySmall)
            if (picking) {
                val state = rememberDatePickerState(
                    selectableDates = object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= System.currentTimeMillis() - 86_400_000L
                    },
                )
                DatePickerDialog(
                    onDismissRequest = { picking = false },
                    confirmButton = {
                        TextButton({
                            expires = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            picking = false
                        }) { Text(stringResource(R.string.w_admin_tokens_done)) }
                    },
                ) { DatePicker(state) }
            }
            OutlinedButton({
                writer.run {
                    val r = app.api.write("POST", "api/v1/tokens", buildJsonObject {
                        put("name", JsonPrimitive(name.trim())); put("scopes", JsonArray((listOf("read") + scopes.filter { it != "read" }).map { JsonPrimitive(it) }))
                        put("expires_at", expires?.let { JsonPrimitive(it.atTime(23, 59, 59).atZone(zone).toInstant().toString()) } ?: JsonNull)
                    }.toString())
                    created = r.str("token")
                    name = ""
                    expires = null
                }
            }, enabled = enabled && name.isNotBlank()) { Text(stringResource(R.string.w_admin_tokens_create)) }
        }
        HorizontalDivider()
        if (tokens.data.list().isEmpty()) Text(stringResource(R.string.w_admin_tokens_none))
        val revokeText = stringResource(R.string.w_admin_tokens_revokeConfirm, "%s")
        tokens.data.list().forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.str("name").orEmpty())
                    Text(
                        t.arr("scopes").mapNotNull { (it as? JsonPrimitive)?.content }.map { scopeLabel(it) }.joinToString(", ") + " · " +
                            "${stringResource(R.string.w_admin_tokens_created)} ${formatDate(t.str("created_at"), zone, locale).orEmpty()} · " +
                            "${stringResource(R.string.w_admin_tokens_lastUsed)} ${formatDateTime(t.str("last_used_at"), zone, locale) ?: "—"} · " +
                            "${stringResource(R.string.w_admin_tokens_tokenExpires)} ${formatDate(t.str("expires_at"), zone, locale) ?: stringResource(R.string.w_admin_tokens_neverExpires)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                WriteGuard(app, showNote = false) { enabled ->
                    TextButton({ confirm = revokeText.format(t.str("name").orEmpty()) to "api/v1/tokens/${t.str("id")}" }, enabled = enabled) { Text(stringResource(R.string.w_admin_tokens_revoke)) }
                }
            }
        }
    }
    Section(stringResource(R.string.w_admin_tokens_logins)) {
        Text(stringResource(R.string.w_admin_tokens_loginsHint), style = MaterialTheme.typography.bodySmall)
        if (logins.data.list().isEmpty()) Text(stringResource(R.string.w_admin_tokens_noLogins))
        val endText = stringResource(R.string.w_admin_tokens_endConfirm, "%s")
        val mine = remember { app.tokens.current()?.loginId }
        logins.data.list().forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.str("name").orEmpty() + if (l.str("id") == mine) " ★" else "")
                    Text(
                        "${stringResource(if (l.str("role") == "admin") R.string.w_admin_tokens_roleNames_admin else R.string.w_admin_tokens_roleNames_reader)} · " +
                            "${stringResource(R.string.w_admin_tokens_lastUsed)} ${formatDateTime(l.str("last_used_at"), zone, locale) ?: "—"} · " +
                            "${stringResource(R.string.w_admin_tokens_expires)} ${formatDate(l.str("expires_at"), zone, locale).orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                WriteGuard(app, showNote = false) { enabled ->
                    TextButton({ confirm = endText.format(l.str("name").orEmpty()) to "api/v1/logins/${l.str("id")}" }, enabled = enabled && l.str("id") != mine) {
                        Text(stringResource(R.string.w_admin_tokens_end))
                    }
                }
            }
        }
    }
}

/** A clip Android keeps out of its clipboard preview (API tokens). */
fun sensitiveClip(label: String, text: String): ClipData = ClipData.newPlainText(label, text).apply {
    description.extras = android.os.PersistableBundle().apply {
        putBoolean(if (android.os.Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
}

@Composable
private fun scopeLabel(scope: String): String = when (scope) {
    "read" -> stringResource(R.string.w_admin_tokens_scopeNames_read)
    "write" -> stringResource(R.string.w_admin_tokens_scopeNames_write)
    "admin" -> stringResource(R.string.w_admin_tokens_scopeNames_admin)
    else -> readableId(scope)
}

@Composable
private fun settingGroupLabel(group: String): String = when (group) {
    "storage" -> stringResource(R.string.w_serverSettings_groups_storage)
    "server" -> stringResource(R.string.w_serverSettings_groups_server)
    "security" -> stringResource(R.string.w_serverSettings_groups_security)
    "tracking" -> stringResource(R.string.w_serverSettings_groups_tracking)
    "retention" -> stringResource(R.string.w_serverSettings_groups_retention)
    "backups" -> stringResource(R.string.w_serverSettings_groups_backups)
    "map" -> stringResource(R.string.w_serverSettings_groups_map)
    else -> readableId(group)
}

@Composable
private fun tailscaleState(state: String): String = when (state) {
    "Running" -> stringResource(R.string.w_settings_tailscale_stateRunning)
    "Stopped" -> stringResource(R.string.w_settings_tailscale_stateStopped)
    "NeedsLogin" -> stringResource(R.string.w_settings_tailscale_stateNeedsLogin)
    "NeedsMachineAuth" -> stringResource(R.string.w_settings_tailscale_stateNeedsMachineAuth)
    else -> stringResource(R.string.w_settings_tailscale_stateStarting)
}
