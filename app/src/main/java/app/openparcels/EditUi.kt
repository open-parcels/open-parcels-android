package app.openparcels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** A small "waiting to be sent" marker on queued items. */
@Composable
fun PendingMarker(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Refresh, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.pending), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

/** Why the edit buttons are greyed out. */
@Composable
fun ReadOnlyNote() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.read_only_edits), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A card of edit buttons; disabled with a note when this login may only read. */
@Composable
fun ActionsCard(enabled: Boolean, actions: List<Pair<Int, () -> Unit>>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { (label, onClick) ->
                    OutlinedButton(onClick, enabled = enabled) { Text(stringResource(label)) }
                }
            }
            if (!enabled) ReadOnlyNote()
            else Text(stringResource(R.string.offline_edits), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun RenameDialog(current: String?, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var text by remember { mutableStateOf(current.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it.take(120) }, label = { Text(stringResource(R.string.label)) }, singleLine = true)
                Text(stringResource(R.string.label_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton({ onSave(text.trim().ifEmpty { null }) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun AddParcelDialog(onDismiss: () -> Unit, onAdd: (Change.AddParcel) -> Unit) {
    var number by remember { mutableStateOf("") }
    var carrier by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    val valid = number.trim().length in 4..64
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_parcel)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(number, { number = it.take(64) }, label = { Text(stringResource(R.string.tracking_number)) }, singleLine = true)
                val book = LocalCarriers.current
                ChoiceMenu(
                    stringResource(R.string.w_parcels_carrier),
                    listOf("" to stringResource(R.string.w_parcels_detectCarrier)) + book.all().map { it.id to it.name },
                    carrier,
                ) { carrier = it }
                Text(stringResource(R.string.w_parcels_carrierHint), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(label, { label = it.take(120) }, label = { Text(stringResource(R.string.label)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                {
                    onAdd(Change.AddParcel(newLocalId(), number.trim(), carrier.ifEmpty { null }, label.trim().ifEmpty { null }))
                },
                enabled = valid,
            ) { Text(stringResource(R.string.add)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
