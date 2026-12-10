package app.openparcels

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun OrdersPane(app: App, twoPane: Boolean, selected: String?, onSelect: (String?) -> Unit, onParcel: (String) -> Unit) {
    if (twoPane) {
        Row(Modifier.fillMaxSize()) {
            OrderList(app, selected, onSelect, null, Modifier.width(400.dp).fillMaxHeight())
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(selected, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "order") { id ->
                    if (id == null) EmptyState(Icons.Filled.Search, stringResource(R.string.select_order), "")
                    else OrderDetail(app, id, null, onParcel, null)
                }
            }
        }
        return
    }
    BackHandler(selected != null) { onSelect(null) }
    SharedTransitionLayout {
        AnimatedContent(selected, label = "order") { id ->
            val scope = SharedScope(this@SharedTransitionLayout, this)
            if (id == null) OrderList(app, null, onSelect, scope, Modifier.fillMaxSize())
            else OrderDetail(app, id, { onSelect(null) }, onParcel, scope)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderList(app: App, selected: String?, onSelect: (String) -> Unit, shared: SharedScope?, modifier: Modifier) {
    var view by rememberSaveable { mutableStateOf(OrderView.OPEN) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(OrderSort.PLACED) }
    val rows by remember { app.db.dao().orders().map { list -> list.map { it.order() to it.search } }.flowOn(Dispatchers.Default) }
        .collectAsStateWithLifecycle(null)
    val lastSync by app.repo.lastSync.collectAsStateWithLifecycle(null)
    val sync by app.repo.state.collectAsStateWithLifecycle()
    val q = query.trim().lowercase()
    val shown = rows?.filter { (o, search) -> o.inView(view) && (q.isEmpty() || q in search) }?.map { it.first }?.let { sortOrders(it, sort) }

    Column(modifier) {
        SearchField(query) { query = it }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            val views = listOf(OrderView.OPEN to R.string.view_open, OrderView.DELIVERED to R.string.view_delivered,
                OrderView.ARCHIVED to R.string.view_archived, OrderView.ALL to R.string.w_orders_views_all_label)
            views.forEachIndexed { i, (v, label) ->
                SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(i, views.size)) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp)) {
            ChoiceMenu(
                stringResource(R.string.sort_by),
                listOf(
                    OrderSort.PLACED to stringResource(R.string.w_orders_columns_placed),
                    OrderSort.NAME to stringResource(R.string.w_orders_columns_order),
                    OrderSort.STATUS to stringResource(R.string.w_orders_columns_status),
                    OrderSort.TOTAL to stringResource(R.string.w_orders_columns_total),
                    OrderSort.RETURN_UNTIL to stringResource(R.string.w_orders_columns_returnUntil),
                ),
                sort,
            ) { sort = it }
        }
        PullToRefreshBox(sync == SyncState.Running, { app.repo.syncNow() }, Modifier.fillMaxSize()) {
            when {
                shown == null || (shown.isEmpty() && rows.isNullOrEmpty() && lastSync == null) ->
                    LazyColumn(Modifier.fillMaxSize()) { items(6) { SkeletonRow() } }
                shown.isEmpty() -> EmptyState(
                    Icons.Filled.ShoppingCart,
                    if (q.isEmpty()) stringResource(R.string.empty_orders) else stringResource(R.string.empty_search, query.trim()),
                    if (q.isEmpty()) stringResource(
                        when (view) {
                            OrderView.OPEN -> R.string.w_orders_views_open_empty
                            OrderView.DELIVERED -> R.string.w_orders_views_delivered_empty
                            OrderView.ARCHIVED -> R.string.w_orders_views_archived_empty
                            OrderView.ALL -> R.string.w_orders_views_all_empty
                        },
                    ) else "",
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(shown, key = { it.id }) { o ->
                        OrderRowView(app, o, o.id == selected, shared, Modifier.animateItem()) { onSelect(o.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderRowView(app: App, o: Order, selected: Boolean, shared: SharedScope?, modifier: Modifier, onClick: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    Surface(color = bg, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            OrderPicture(app, o, Modifier.size(64.dp).sharedPicture("o" + o.id, shared))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(o.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(
                    LocalCarriers.current.name(o.shop),
                    formatDate(o.placedAt, zone, locale),
                    o.total?.let { formatMoney(it.amount, it.currency, locale) },
                ).joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                StatusChip(orderLook(o.status))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderDetail(app: App, id: String, onBack: (() -> Unit)?, onParcel: (String) -> Unit, shared: SharedScope?) {
    val row by remember(id) { app.db.dao().order(id).map { Loaded(it?.order()) }.flowOn(Dispatchers.Default) }.collectAsStateWithLifecycle(null)
    val order = row?.value
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val pending by app.repo.pendingTargets.collectAsStateWithLifecycle(emptyList())
    val editable = remember { canEdit(app.tokens.current()) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    if (deleting) ConfirmDialog(stringResource(R.string.w_orders_deleteQuestion), stringResource(R.string.w_orders_delete), { deleting = false }) {
        deleting = false
        app.repo.submit(Change.DeleteOrder(id))
        onBack?.invoke()
    }
    if (renaming) {
        RenameDialog(order?.label, { renaming = false }) { label ->
            renaming = false
            app.repo.submit(Change.OrderLabel(id, label))
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            TopAppBar(
                title = { Text(stringResource(R.string.order)) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            )
        }
        val o = order
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 760.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (o == null && row != null) {
                    item { Text(stringResource(R.string.not_found), style = MaterialTheme.typography.titleMedium) }
                    return@LazyColumn
                }
                if (o == null) {
                    item { Shimmer(Modifier.fillMaxWidth().height(140.dp)) }
                    return@LazyColumn
                }
                item(key = "head") {
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            OrderPicture(app, o, Modifier.size(96.dp).sharedPicture("o" + o.id, shared))
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(o.title, style = MaterialTheme.typography.titleLarge)
                                StatusChip(orderLook(o.status))
                                if (id in pending) PendingMarker()
                                Text("${LocalCarriers.current.name(o.shop)} · ${o.orderNumber}", style = MaterialTheme.typography.bodyMedium)
                                formatDate(o.placedAt, zone, locale)?.let { Text(stringResource(R.string.placed_on, it), style = MaterialTheme.typography.bodySmall) }
                                o.returnUntil?.let { formatDate(it, zone, locale) }?.let {
                                    Text(stringResource(R.string.return_until, it), style = MaterialTheme.typography.bodySmall)
                                }
                                o.total?.let { t ->
                                    val money = formatMoney(t.amount, t.currency, locale)
                                    Text(
                                        stringResource(R.string.total) + ": " + if (t.partial) stringResource(R.string.total_partial, money) else money,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                if (o.digital) Text(stringResource(R.string.w_orders_digitalNoParcel), style = MaterialTheme.typography.labelMedium)
                                Text(
                                    stringResource(
                                        when {
                                            o.archiveMode == "archived" -> R.string.w_orders_archive_archived
                                            o.archiveMode == "kept" -> R.string.w_orders_archive_kept
                                            o.status == "cancelled" || o.status == "refunded" -> if (o.archived) R.string.w_orders_archive_endedArchived else R.string.w_orders_archive_endedPending
                                            o.archived -> R.string.w_orders_archive_parcelsArchived
                                            else -> R.string.w_orders_archive_parcelsPending
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item(key = "actions") {
                    ActionsCard(
                        editable,
                        listOfNotNull(
                            R.string.rename to { renaming = true },
                            (if (o.archived) R.string.w_orders_unarchive else R.string.w_orders_archiveAction) to
                                { app.repo.submit(Change.OrderArchived(id, !o.archived)) },
                            if (o.archiveMode != "automatic") R.string.w_orders_archiveAutomatically to { app.repo.submit(Change.OrderArchived(id, null)) } else null,
                            R.string.w_orders_delete to { deleting = true },
                        ),
                    )
                }
                o.url?.let { url ->
                    item(key = "shop") {
                        FilledTonalButton({ openUrl(context, url) }, Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.open_shop))
                        }
                    }
                }
                item(key = "parcels-h") {
                    Column {
                        Text(stringResource(R.string.parcels), style = MaterialTheme.typography.titleMedium)
                        if (o.parcelCount > 0) Text(stringResource(R.string.parcel_count, o.deliveredCount, o.parcelCount), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (o.parcels.isEmpty()) item(key = "no-parcels") { Text(stringResource(R.string.no_parcels_yet), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(o.parcels, key = { "p-" + it.id }) { p ->
                    Card(Modifier.fillMaxWidth().clickable { onParcel(p.id) }) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(p.displayName.ifBlank { p.trackingNumber }, style = MaterialTheme.typography.titleSmall)
                            Text("${LocalCarriers.current.name(p.carrier)} · ${p.trackingNumber}", style = MaterialTheme.typography.bodySmall)
                            StatusChip(parcelLook(p.status))
                            if (!p.delivered) expectedText(expectedOf(p.expectedDays, null, null, LocalDate.now(zone), zone, locale))?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                if (o.returns.isNotEmpty()) {
                    item(key = "returns-h") { SectionTitle(stringResource(R.string.w_returns_title)) }
                    items(o.returns, key = { "r-" + it.id }) { r -> ReturnCard(r, onParcel) }
                }
                if (o.items.isNotEmpty()) {
                    item(key = "items-h") { Text(stringResource(R.string.items), style = MaterialTheme.typography.titleMedium) }
                    items(o.items.size, key = { "i-$it" }) { i ->
                        val item = o.items[i]
                        val parcel = o.parcels.firstOrNull { it.id == item.parcelId }
                        Column {
                            ItemRow(item, parcel?.status)
                            Text(
                                if (parcel != null) stringResource(R.string.w_orders_itemIn, parcel.trackingNumber) else stringResource(R.string.w_orders_itemParcelUnknown),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 60.dp).heightIn(min = 48.dp).let { m -> if (parcel != null) m.clickable { onParcel(parcel.id) } else m },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The order's item pictures, else the shop's logo or monogram. */
@Composable
fun OrderPicture(app: App, o: Order, modifier: Modifier) {
    if (o.items.any { it.imageUrl != null }) Picture(app.api.orderPictureUrl(o.id), ParcelIcon, modifier)
    else CarrierTile(o.shop, modifier)
}
