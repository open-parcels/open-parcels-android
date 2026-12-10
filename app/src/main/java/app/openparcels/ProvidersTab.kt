package app.openparcels

import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@Composable
private fun tierLabel(tier: String?): String = stringResource(
    when (tier) {
        "builtin" -> R.string.w_providers_tier_builtin
        "verified" -> R.string.w_providers_tier_verified
        "custom" -> R.string.w_providers_tier_custom
        else -> R.string.w_providers_tier_community
    },
)

@Composable
private fun kindLabel(kind: String?): String = stringResource(
    when (kind) {
        "theme" -> R.string.w_providers_kind_theme
        "consumer" -> R.string.w_providers_kind_consumer
        else -> R.string.w_providers_kind_provider
    },
)

/** Carrier plugins (providers, consumers and themes from repositories): the web's ProvidersPage. */
@Composable
fun ProvidersTab(app: App, themesOnly: Boolean) {
    var tab by rememberSaveable { mutableStateOf("installed") }
    var source by rememberSaveable { mutableStateOf("verified") }
    val installed = rememberRemote(app, "providers-installed", "api/v1/providers/installed")
    val available = rememberRemote(app, "providers-available:$source", "api/v1/providers/available", mapOf("source" to source))
    var consent by remember { mutableStateOf<InstallRequest?>(null) }
    var fromUrl by remember { mutableStateOf(false) }
    val writer = rememberWriter { installed.reload(); available.reload() }
    val context = LocalContext.current
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) writer.run {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@run
            val body = buildJsonObject { put("file", JsonPrimitive(Base64.encodeToString(bytes, Base64.NO_WRAP))) }
            app.api.write("POST", "api/v1/providers/upload", body.toString())
        }
    }
    consent?.let { r -> ConsentDialog(app, r.url, r.ref, r.source, { consent = null }) { consent = null; installed.reload(); available.reload() } }
    if (fromUrl) UrlDialog({ fromUrl = false }) { url, ref -> fromUrl = false; consent = InstallRequest(url, ref, "url") }
    val wantKind: (String?) -> Boolean = { k -> if (themesOnly) k == "theme" else k != "theme" }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RemoteStatus(installed)
        Text(stringResource(if (themesOnly) R.string.w_themes_intro else R.string.w_providers_intro), style = MaterialTheme.typography.bodyMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val tabs = listOf("installed" to R.string.w_providers_tabs_installed, "available" to R.string.w_providers_tabs_available)
            tabs.forEachIndexed { i, (v, l) -> SegmentedButton(tab == v, { tab = v }, SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(stringResource(l)) } }
        }
        WriteGuard(app) { enabled ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({ fromUrl = true }, enabled = enabled) { Text(stringResource(R.string.w_providers_installFromUrl)) }
                OutlinedButton({ upload.launch(arrayOf("*/*")) }, enabled = enabled) { Text(stringResource(R.string.w_providers_upload)) }
                OutlinedButton({ installed.reload(); available.reload() }) { Text(stringResource(R.string.w_providers_refresh)) }
            }
        }
        if (tab == "installed") {
            if (themesOnly) ThemesList(app)
            installed.data.arr("items").filter { wantKind(it.str("kind")) }.forEach { item -> InstalledCard(app, item, writer) { consent = it } }
            if (!themesOnly) CarrierThemeSwitches(app)
        } else {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val sources = listOf("verified" to R.string.w_providers_source_verified, "community" to R.string.w_providers_source_community)
                sources.forEachIndexed { i, (v, l) -> SegmentedButton(source == v, { source = v }, SegmentedButtonDefaults.itemShape(i, sources.size)) { Text(stringResource(l)) } }
            }
            RemoteStatus(available)
            if (source == "community") Text(stringResource(R.string.w_providers_community_warning), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            available.data.str("error")?.let { Text(stringResource(R.string.w_providers_registryError, it), color = MaterialTheme.colorScheme.error) }
            val items = available.data.arr("items").filter { wantKind(it.str("kind")) }
            if (items.isEmpty()) Text(stringResource(R.string.w_providers_empty))
            items.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.str("name").orEmpty(), style = MaterialTheme.typography.titleMedium)
                        Text("${kindLabel(item.str("kind"))} · ${tierLabel(item.str("tier"))} · ${stringResource(R.string.w_providers_version, item.str("version").orEmpty())}", style = MaterialTheme.typography.bodySmall)
                        item.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        item.int("stars")?.let { Text(stringResource(R.string.w_providers_stars, it.toString()), style = MaterialTheme.typography.bodySmall) }
                        item.str("similar_to")?.let { Text(stringResource(R.string.w_providers_similarTo, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        WriteGuard(app) { enabled ->
                            if (item.bool("installed") == true) Text(stringResource(R.string.w_providers_installed))
                            else OutlinedButton({ installFromRegistry(item)?.let { consent = it } }, enabled = enabled) {
                                Text(stringResource(R.string.w_providers_details))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledCard(app: App, item: JsonElement, writer: Writer, onUpdate: (InstallRequest) -> Unit) {
    val kind = item.str("kind").orEmpty()
    val id = item.str("id").orEmpty()
    var removing by remember { mutableStateOf(false) }
    if (removing) ConfirmDialog(stringResource(R.string.w_providers_uninstallQuestion, item.str("name").orEmpty()), stringResource(R.string.w_providers_uninstall), { removing = false }) {
        removing = false
        writer.run { app.api.write("DELETE", "api/v1/providers/$kind/$id") }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CarrierTile(id, Modifier.heightIn(max = 40.dp).aspectRatio(1f))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(item.str("name").orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text("${kindLabel(kind)} · ${tierLabel(item.str("tier"))} · ${stringResource(R.string.w_providers_version, item.str("version").orEmpty())}", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (item.bool("declarative") == true) Text(stringResource(R.string.w_providers_declarative), style = MaterialTheme.typography.bodySmall)
            val readsFrom = item.arr("reads_email_from").mapNotNull { (it as? JsonPrimitive)?.content }
            if (readsFrom.isNotEmpty()) Text(stringResource(R.string.w_providers_readsEmailFrom, readsFrom.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
            item.str("blocked")?.let { Text(stringResource(R.string.w_providers_blocked), color = MaterialTheme.colorScheme.error) }
            item.obj("update")?.let { u ->
                Text(stringResource(R.string.w_providers_updateAsks, u.str("version").orEmpty()), style = MaterialTheme.typography.bodySmall)
            }
            if (item.str("tier") != "builtin") {
                WriteGuard(app) { enabled ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.w_providers_autoUpdate), Modifier.weight(1f))
                        Switch(
                            item.bool("auto_update") == true,
                            { on -> writer.run { app.api.write("PATCH", "api/v1/providers/$kind/$id", """{"auto_update":$on}""") } },
                            enabled = enabled && item.bool("auto_update_fixed") != true,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item.obj("update")?.let { u ->
                            OutlinedButton({ installUpdate(item)?.let(onUpdate) }, enabled = enabled) {
                                Text(stringResource(R.string.w_providers_updateAnyway))
                            }
                        }
                        item.str("previous_version")?.let { prev ->
                            OutlinedButton({ writer.run { app.api.write("POST", "api/v1/providers/$kind/$id/rollback") } }, enabled = enabled) {
                                Text(stringResource(R.string.w_providers_rollback, prev))
                            }
                        }
                        OutlinedButton({ removing = true }, enabled = enabled) { Text(stringResource(R.string.w_providers_uninstall)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun UrlDialog(onDismiss: () -> Unit, onCheck: (String, String?) -> Unit) {
    var url by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.w_providers_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.w_providers_dialog_url)) }, singleLine = true)
                Text(stringResource(R.string.w_providers_dialog_urlHint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(ref, { ref = it }, label = { Text(stringResource(R.string.w_providers_dialog_ref)) }, singleLine = true)
                Text(stringResource(R.string.w_providers_dialog_refHint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ onCheck(url.trim(), ref.trim().ifEmpty { null }) }, enabled = url.isNotBlank()) { Text(stringResource(R.string.w_providers_dialog_check)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.w_providers_dialog_cancel)) } },
    )
}

/** What a repository offers and may reach, before anything is installed (the consent screen). */
@Composable
private fun ConsentDialog(app: App, url: String, ref: String?, source: String, onDismiss: () -> Unit, onDone: () -> Unit) {
    var offer by remember { mutableStateOf<JsonElement?>(null) }
    var understood by remember { mutableStateOf(source == "verified") }
    val writer = rememberWriter(onDone)
    val checker = rememberWriter {}
    androidx.compose.runtime.LaunchedEffect(url, ref) {
        checker.run {
            offer = app.api.write("POST", "api/v1/providers/check", buildJsonObject {
                put("url", JsonPrimitive(url)); ref?.let { put("ref", JsonPrimitive(it)) }
            }.toString())
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.w_providers_dialog_title)) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val o = offer
                if (o == null) {
                    Text(stringResource(R.string.w_providers_dialog_checking))
                    return@Column
                }
                Text(stringResource(R.string.w_providers_dialog_offered, o.str("version").orEmpty(), o.str("commit").orEmpty().take(10)))
                if (source != "verified") Text(stringResource(R.string.w_providers_dialog_customNotice), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                o.arr("items").forEach { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${item.str("name").orEmpty()} (${kindLabel(item.str("kind"))})", style = MaterialTheme.typography.titleSmall)
                            item.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            val hosts = item.arr("hosts").mapNotNull { (it as? JsonPrimitive)?.content }
                            Text(
                                if (hosts.isEmpty()) stringResource(R.string.w_providers_dialog_noHosts) else stringResource(R.string.w_providers_dialog_hosts) + ": " + hosts.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            val emails = item.arr("email_domains").mapNotNull { (it as? JsonPrimitive)?.content }
                            if (emails.isNotEmpty()) Text(stringResource(R.string.w_providers_dialog_emails) + ": " + emails.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                            val refusal = item.str("refusal")
                            if (refusal != null) {
                                Text(item.str("detail") ?: refusal, color = MaterialTheme.colorScheme.error)
                            } else {
                                OutlinedButton({
                                    writer.run {
                                        app.api.write("POST", "api/v1/providers/install", buildJsonObject {
                                            put("url", JsonPrimitive(url)); ref?.let { put("ref", JsonPrimitive(it)) }
                                            put("kind", JsonPrimitive(item.str("kind").orEmpty())); put("id", JsonPrimitive(item.str("id").orEmpty()))
                                            put("source", JsonPrimitive(source))
                                        }.toString())
                                    }
                                }, enabled = understood) { Text(stringResource(R.string.w_providers_install)) }
                            }
                        }
                    }
                }
                if (source != "verified") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(understood, { understood = it })
                        Text(stringResource(R.string.w_providers_dialog_understand))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** "Enable theme": which carrier themes the theme menu offers. */
@Composable
private fun CarrierThemeSwitches(app: App) {
    val carriers = rememberRemote(app, "carriers-full", "api/v1/carriers")
    val writer = rememberWriter(carriers.reload)
    carriers.data.list().forEach { c ->
        c.arr("themes").forEach { theme ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${stringResource(R.string.w_providers_enableTheme)}: ${theme.str("name").orEmpty()}")
                    Text(stringResource(R.string.w_providers_enableThemeHint), style = MaterialTheme.typography.bodySmall)
                }
                WriteGuard(app, showNote = false) { enabled ->
                    Switch(theme.bool("enabled") == true, { on ->
                        writer.run { app.api.write("PUT", "api/v1/carriers/${c.str("id")}/themes/${theme.str("id")}", """{"enabled":$on}""") }
                    }, enabled = enabled)
                }
            }
        }
    }
}

/** The server's themes with previews; choosing one gives this app its accent colours. */
@Composable
private fun ThemesList(app: App) {
    val themes = rememberRemote(app, "themes", "api/v1/themes")
    var chosen by remember { mutableStateOf(AppTheme.chosen(app)) }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.theme_system), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            androidx.compose.material3.RadioButton(chosen == null, { chosen = null; AppTheme.choose(app, null, null, null) })
        }
    }
    themes.data.list().forEach { t ->
        val id = t.str("id") ?: return@forEach
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.str("name").orEmpty(), style = MaterialTheme.typography.titleMedium)
                        t.str("description")?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    androidx.compose.material3.RadioButton(chosen == id, {
                        chosen = id
                        AppTheme.choose(app, id, t.obj("light").str("accent"), t.obj("dark").str("accent"))
                    })
                }
                t.str("preview")?.let { p ->
                    AsyncImage(
                        app.api.absolute(p), stringResource(R.string.w_themes_previewAlt, t.str("name").orEmpty()),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
                    )
                }
            }
        }
    }
    Text(stringResource(R.string.theme_hint), style = MaterialTheme.typography.bodySmall)
}

/** What the install endpoint gets, as the web sends it: the source is the tier, the ref a commit. */
data class InstallRequest(val url: String, val ref: String?, val source: String)

/** An item from the registry or community list. */
fun installFromRegistry(item: JsonElement): InstallRequest? {
    val repo = item.str("repository") ?: return null
    val tier = item.str("tier")
    return InstallRequest(repo, item.str("commit"), if (tier == "verified" || tier == "community") tier else "url")
}

/** The waiting update of an installed item (web: ref = update.commit, source = its tier). */
fun installUpdate(item: JsonElement): InstallRequest? {
    val repo = item.str("repository") ?: return null
    val update = item.obj("update") ?: return null
    val tier = item.str("tier")
    return InstallRequest(repo, update.str("commit"), if (tier == "verified" || tier == "community") tier else "url")
}
