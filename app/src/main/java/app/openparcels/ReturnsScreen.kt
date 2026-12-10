package app.openparcels

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import java.time.ZoneId
import java.util.Locale

private val CLOSED_RETURNS = setOf("refunded", "rejected", "cancelled", "expired")

/** The server's return views (returns/service.ts). */
fun returnInView(status: String, view: String): Boolean = when (view) {
    "open" -> status !in CLOSED_RETURNS
    "closed" -> status in CLOSED_RETURNS
    else -> true
}

/** The parcel status whose colour a return status borrows (as the web). */
fun returnColourStatus(status: String): String = when (status) {
    "requested", "label_created" -> "registered"
    "dropped_off", "in_transit" -> "in_transit"
    "received" -> "out_for_delivery"
    "refunded" -> "delivered"
    "rejected", "expired" -> "problem"
    else -> "unknown"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReturnsScreen(app: App, onOrder: (String) -> Unit, onParcel: (String) -> Unit) {
    val json by app.repo.returns.collectAsStateWithLifecycle(null)
    val all = remember(json) { json?.let { runCatching { ApiJson.decodeFromString(ListSerializer(OrderReturn.serializer()), it) }.getOrNull() } }
    var view by rememberSaveable { mutableStateOf("open") }
    val sync by app.repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val shown = all?.filter { returnInView(it.status, view) }
    Column(Modifier.fillMaxSize()) {
        PageTitle(stringResource(R.string.w_returns_title), shown?.size)
        val tabs = listOf(
            "open" to R.string.w_returns_views_open_label,
            "closed" to R.string.w_returns_views_closed_label,
            "all" to R.string.w_returns_views_all_label,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            tabs.forEachIndexed { i, (v, label) ->
                SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(stringResource(label), maxLines = 1) }
            }
        }
        PullToRefreshBox(sync == SyncState.Running, { scope.launch { app.repo.syncAll() } }, Modifier.fillMaxSize()) {
            when {
                shown == null -> LazyColumn(Modifier.fillMaxSize()) { items(4) { SkeletonRow() } }
                shown.isEmpty() -> EmptyState(
                    Icons.Filled.Refresh,
                    stringResource(
                        when (view) {
                            "open" -> R.string.w_returns_views_open_empty
                            "closed" -> R.string.w_returns_views_closed_empty
                            else -> R.string.w_returns_views_all_empty
                        },
                    ),
                    "",
                )
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        Modifier.widthIn(max = 760.dp).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(shown, key = { it.id }) { r -> ReturnCard(r, onParcel, Modifier.animateItem(), onOrder) }
                    }
                }
            }
        }
    }
}

@Composable
fun PageTitle(title: String, count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One return: status, deadline, where to hand it in, cost, refund, reason, tracking and label. */
@Composable
fun ReturnCard(r: OrderReturn, onParcel: (String) -> Unit, modifier: Modifier = Modifier, onOrder: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val carriers = LocalCarriers.current
    val locale = Locale.getDefault()
    val look = parcelLook(returnColourStatus(r.status))
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Refresh, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.items.joinToString(", ") { it.title }.ifEmpty { stringResource(R.string.w_returns_untitled) }, style = MaterialTheme.typography.titleMedium)
                    if (onOrder != null && r.orderId.isNotEmpty()) {
                        Text(
                            "${carriers.name(r.shop)} ${r.orderNumber}",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.clickable { onOrder(r.orderId) },
                        )
                    }
                }
                StatusChip(look, labelText = returnStatusLabel(r.status))
            }
            r.returnBy?.let { formatDate(it, ZoneId.systemDefault(), locale) }?.let { Fact(stringResource(R.string.w_returns_returnBy), it) }
            if (r.dropOff.isNotEmpty()) {
                Fact(
                    stringResource(R.string.w_returns_dropOff),
                    r.dropOff.map { d -> d.description ?: (dropOffLabel(d.kind) + (d.carrier?.let { " (${carriers.name(it)})" } ?: "")) }.joinToString("\n"),
                )
            }
            r.cost?.let { c ->
                val text = when {
                    c.free -> stringResource(R.string.w_returns_free)
                    c.amount == null -> stringResource(R.string.w_returns_costsMoney)
                    else -> stringResource(R.string.w_returns_costs, formatMoney(c.amount, c.currency ?: "EUR", locale))
                }
                Fact(stringResource(R.string.w_returns_cost), text)
            }
            r.refund?.let { f ->
                val amount = if (f.amount != null) formatMoney(f.amount, f.currency ?: "EUR", locale) else ""
                Fact(
                    stringResource(R.string.w_returns_refund),
                    stringResource(if (f.status == "issued") R.string.w_returns_refunded else R.string.w_returns_refundExpected, amount).trim(),
                )
            }
            r.reason?.let { Fact(stringResource(R.string.w_returns_reason), it) }
            r.trackingNumber?.let { number ->
                Column(Modifier.let { m -> r.parcelId?.let { id -> m.clickable { onParcel(id) } } ?: m }) {
                    Text(stringResource(R.string.w_returns_tracking), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(number, fontFamily = FontFamily.Monospace, color = if (r.parcelId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
            r.labelUrl?.takeIf { it.startsWith("http") }?.let { url ->
                FilledTonalButton({ context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }) { Text(stringResource(R.string.w_returns_label)) }
            }
        }
    }
}
