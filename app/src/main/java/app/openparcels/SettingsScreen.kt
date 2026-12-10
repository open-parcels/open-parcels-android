package app.openparcels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.Locale

@Composable
fun SettingsScreen(app: App) {
    val context = LocalContext.current
    val creds = remember { app.tokens.current() }
    val lastSync by app.repo.lastSync.collectAsStateWithLifecycle(null)
    val sync by app.repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var signingOut by remember { mutableStateOf(false) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }

    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.tab_settings), style = MaterialTheme.typography.headlineSmall)
            Section(stringResource(R.string.server)) {
                Text(creds?.server.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                if (creds?.anonymous == true) {
                    Text(stringResource(R.string.read_only_no_sign_in), style = MaterialTheme.typography.bodyMedium)
                    Button({ signingOut = true; scope.launch { app.signOut() } }, enabled = !signingOut, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.sign_in))
                    }
                } else {
                    val role = if (creds?.role == "reader") R.string.role_reader else R.string.role_admin
                    Text(stringResource(R.string.signed_in_as, stringResource(role)), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.sign_out_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        { signingOut = true; scope.launch { app.signOut() } },
                        enabled = !signingOut,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.sign_out)) }
                }
            }
            Section(stringResource(R.string.sync_now)) {
                val last = formatDateTime(lastSync, ZoneId.systemDefault(), Locale.getDefault())
                Text(if (last == null) stringResource(R.string.never_synced) else stringResource(R.string.last_sync, last))
                Text(stringResource(R.string.sync_auto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton({ scope.launch { app.repo.syncAll() } }, enabled = sync != SyncState.Running, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (sync == SyncState.Running) R.string.syncing else R.string.sync_now))
                }
            }
            Section(stringResource(R.string.push_title)) {
                val push by Push.state.collectAsStateWithLifecycle()
                val activity = context as? android.app.Activity
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(stringResource(R.string.push_switch), Modifier.weight(1f))
                    androidx.compose.material3.Switch(
                        push != Push.State.OFF,
                        { on -> if (on) activity?.let { Push.enable(it) } else Push.disable(context) },
                        enabled = creds?.anonymous != true,
                    )
                }
                Text(
                    stringResource(
                        when (push) {
                            Push.State.OFF -> R.string.push_hint
                            Push.State.NO_DISTRIBUTOR -> R.string.push_no_distributor
                            Push.State.WAITING -> R.string.push_waiting
                            Push.State.REGISTERED -> R.string.push_registered
                            Push.State.SERVER_UNSUPPORTED -> R.string.push_server_unsupported
                            Push.State.FAILED -> R.string.push_failed
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (push == Push.State.NO_DISTRIBUTOR) {
                    androidx.compose.material3.TextButton({
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, "https://f-droid.org/packages/io.heckel.ntfy/".toUri()))
                    }) { Text(stringResource(R.string.push_get_ntfy)) }
                }
            }
            Section(stringResource(R.string.language)) {
                val activity = context as? android.app.Activity
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Language.CHOICES.forEach { tag ->
                        androidx.compose.material3.FilterChip(
                            Language.chosen(context) == tag,
                            { activity?.let { Language.choose(it, tag) } },
                            { Text(tag?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.forLanguageTag(it)) } ?: stringResource(R.string.language_system)) },
                        )
                    }
                }
            }
            Section(stringResource(R.string.appearance)) {
                Text(stringResource(R.string.appearance_hint), style = MaterialTheme.typography.bodyMedium)
            }
            Section(stringResource(R.string.about)) {
                Text(stringResource(R.string.version, version))
                Text(stringResource(R.string.read_only_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
