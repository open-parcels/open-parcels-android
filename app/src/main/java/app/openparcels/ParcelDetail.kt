package app.openparcels

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParcelDetail(app: App, id: String, onBack: (() -> Unit)?, onOrder: (String) -> Unit, shared: SharedScope?) {
    val parcel by remember(id) { app.db.dao().parcel(id).map { it?.parcel() } }.collectAsStateWithLifecycle(null)
    LaunchedEffect(id) { app.repo.refreshParcel(id) }
    val pending by app.repo.pendingTargets.collectAsStateWithLifecycle(emptyList())
    val editable = remember { canEdit(app.tokens.current()) }
    val scope = rememberCoroutineScope()
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        RenameDialog(parcel?.label, { renaming = false }) { label ->
            renaming = false
            scope.launch { app.repo.edit(Change.ParcelLabel(id, label)) }
        }
    }
    val edit: (Change) -> Unit = { c -> scope.launch { app.repo.edit(c) } }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(parcel?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            },
        )
        val p = parcel
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 760.dp).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (p == null) {
                    item { Shimmer(Modifier.fillMaxWidth().height(160.dp)) }
                    items(4) { Shimmer(Modifier.fillMaxWidth().height(56.dp)) }
                } else {
                    parcelContent(app, p, shared, onOrder, id in pending)
                    item(key = "actions") {
                        ActionsCard(
                            editable,
                            listOf(
                                R.string.rename to { renaming = true },
                                (if (p.archivedAt == null) R.string.archive else R.string.unarchive) to
                                    { edit(Change.ParcelArchived(id, p.archivedAt == null)) },
                                (if (p.manualStatus == null) R.string.mark_delivered else R.string.clear_manual_status) to
                                    { edit(Change.ParcelManualStatus(id, if (p.manualStatus == null) "delivered" else null)) },
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun LazyListScope.parcelContent(app: App, p: Parcel, shared: SharedScope?, onOrder: (String) -> Unit, pending: Boolean) {
    item(key = "head") { Header(app, p, shared, pending) }
    item(key = "facts") { Facts(p) }
    if (p.orders.isNotEmpty()) {
        item(key = "orders") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.order), style = MaterialTheme.typography.titleMedium)
                    p.orders.forEach { o ->
                        Text(
                            "${o.shop} · ${o.orderNumber}",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().clickable { onOrder(o.id) }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
    if (p.items.isNotEmpty()) {
        item(key = "items-h") { Text(stringResource(R.string.items), style = MaterialTheme.typography.titleMedium) }
        items(p.items.size, key = { "item-$it" }) { ItemRow(p.items[it]) }
    }
    item(key = "tl-h") { Text(stringResource(R.string.timeline), style = MaterialTheme.typography.titleMedium) }
    val events = timelineOf(p)
    if (events.isEmpty()) {
        item(key = "tl-none") { Text(stringResource(R.string.no_events), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } else {
        items(events.size, key = { "ev-$it" }) { i -> EventRow(events[i], first = i == 0, last = i == events.size - 1) }
    }
}

@Composable
private fun Header(app: App, p: Parcel, shared: SharedScope?, pending: Boolean) {
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Picture(app.api.parcelPictureUrl(p.id), Icons.Filled.ShoppingCart, Modifier.size(96.dp).sharedPicture(p.id, shared))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleLarge)
                    StatusChip(parcelLook(p.status))
                    if (pending) PendingMarker()
                    val sub = if (p.delivered) {
                        formatDateTime(p.deliveredAt, zone, locale)?.let { stringResource(R.string.delivered_on, it) }
                    } else {
                        val prediction = p.prediction
                        expectedText(
                            if (prediction != null) expectedOf(null, prediction.from, prediction.to, LocalDate.now(zone), zone, locale)
                            else expectedOf(p.expectedDays, p.expectedFrom, p.expectedTo, LocalDate.now(zone), zone, locale),
                        )
                    }
                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(16.dp))
            JourneyIndicator(p.status)
        }
    }
}

@Composable
private fun Facts(p: Parcel) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.tracking_number), style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.trackingNumber, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                OutlinedButton({
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("tracking", p.trackingNumber)))
                        copied = true
                    }
                }) { Text(stringResource(if (copied) R.string.copied else R.string.copy)) }
            }
            Fact(R.string.carrier, p.carrier)
            p.sender?.let { Fact(R.string.sender, it) }
            p.pickupPoint?.let { Fact(R.string.pickup_point, it) }
            p.url?.let { url ->
                FilledTonalButton({ context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.open_carrier))
                }
            }
        }
    }
}

@Composable
fun Fact(label: Int, value: String) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun ItemRow(item: Item) {
    val locale = Locale.getDefault()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Picture(item.imageUrl, Icons.Filled.ShoppingCart, Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                item.quantity?.takeIf { it > 1 }?.let { stringResource(R.string.quantity, it) },
                if (item.price != null && item.currency != null) formatMoney(item.price, item.currency, locale) else null,
            ).joinToString(" ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One line of the journey, newest first. */
data class Event(val at: String, val status: String?, val text: String, val location: String?)

fun timelineOf(p: Parcel): List<Event> {
    val fromTimeline = p.timeline.filter { it.kind == "tracking" || it.kind == "status" || it.kind == "live" }
        .map { Event(it.at, it.status, it.text ?: it.value.orEmpty(), it.location) }
    val events = fromTimeline.ifEmpty { p.history.map { Event(it.timestamp, it.status, it.rawStatus, it.location) } }
    return events.sortedByDescending { it.at }
}

@Composable
private fun EventRow(e: Event, first: Boolean, last: Boolean) {
    val zone = ZoneId.systemDefault()
    val look = parcelLook(e.status ?: "unknown")
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        Column(Modifier.width(28.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(2.dp).height(8.dp).background(if (first) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.outlineVariant))
            Box(Modifier.size(if (first) 16.dp else 12.dp).clip(CircleShape).background(if (first) look.content else MaterialTheme.colorScheme.outline))
            if (!last) Box(Modifier.width(2.dp).weight(1f).background(MaterialTheme.colorScheme.outlineVariant))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(bottom = 14.dp)) {
            Text(e.text.ifBlank { stringResource(look.label) }, style = MaterialTheme.typography.bodyLarge)
            val meta = listOfNotNull(formatDateTime(e.at, zone, Locale.getDefault()), e.location).joinToString(" · ")
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 36.dp), color = MaterialTheme.colorScheme.surface)
}
