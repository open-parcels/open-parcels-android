package app.openparcels

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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

/** Lets the picture fly between a list row and the detail on phones. */
@OptIn(ExperimentalSharedTransitionApi::class)
class SharedScope(val shared: SharedTransitionScope, val visibility: AnimatedVisibilityScope)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPicture(key: String, scope: SharedScope?): Modifier {
    if (scope == null) return this
    return with(scope.shared) {
        this@sharedPicture.sharedElement(rememberSharedContentState("picture-$key"), scope.visibility)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun ParcelsPane(app: App, twoPane: Boolean, selected: String?, onSelect: (String?) -> Unit, onOrder: (String) -> Unit) {
    if (twoPane) {
        Row(Modifier.fillMaxSize()) {
            ParcelList(app, selected, onSelect, null, Modifier.width(400.dp).fillMaxHeight())
            VerticalDivider()
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AnimatedContent(selected, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "detail") { id ->
                    if (id == null) {
                        EmptyState(Icons.Filled.Search, stringResource(R.string.select_parcel), "")
                    } else {
                        ParcelDetail(app, id, onBack = null, onOrder = onOrder, shared = null)
                    }
                }
            }
        }
        return
    }
    BackHandler(selected != null) { onSelect(null) }
    SharedTransitionLayout {
        AnimatedContent(selected, label = "parcel") { id ->
            val scope = SharedScope(this@SharedTransitionLayout, this)
            if (id == null) {
                ParcelList(app, null, onSelect, scope, Modifier.fillMaxSize())
            } else {
                ParcelDetail(app, id, onBack = { onSelect(null) }, onOrder = onOrder, shared = scope)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParcelList(app: App, selected: String?, onSelect: (String) -> Unit, shared: SharedScope?, modifier: Modifier) {
    var view by rememberSaveable { mutableStateOf(ParcelView.ACTIVE) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(ParcelSort.UPDATED) }
    var carrier by rememberSaveable { mutableStateOf<String?>(null) }
    val book = LocalCarriers.current
    val rows by remember { app.db.dao().parcels().map { list -> list.map { it.parcel() to it.search } }.flowOn(Dispatchers.Default) }
        .collectAsStateWithLifecycle(null)
    val lastSync by app.repo.lastSync.collectAsStateWithLifecycle(null)
    val sync by app.repo.state.collectAsStateWithLifecycle()
    val pending by app.repo.pendingTargets.collectAsStateWithLifecycle(emptyList())
    var adding by remember { mutableStateOf(false) }
    val editable = remember { canEdit(app.tokens.current()) }
    if (adding) AddParcelDialog({ adding = false }) { change -> adding = false; app.repo.submit(change) }
    val q = query.trim().lowercase()
    val inView = rows?.filter { (p, search) -> view.matches(p) && (q.isEmpty() || q in search) }?.map { it.first }
    val shown = inView?.filter { carrier == null || it.carrier == carrier }?.let { sortParcels(it, sort, book::name, newestFirst = view == ParcelView.DELIVERED && sort == ParcelSort.EXPECTED) }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SearchField(query) { query = it } }
            // At the top, not as a corner FAB: floating video windows cover the bottom-right corner.
            if (editable) {
                androidx.compose.material3.FilledTonalIconButton({ adding = true }, Modifier.padding(top = 8.dp, end = 12.dp)) {
                    Icon(Icons.Filled.Add, stringResource(R.string.add_parcel))
                }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            val views = listOf(ParcelView.ACTIVE to R.string.view_active, ParcelView.DELIVERED to R.string.view_delivered,
                ParcelView.ARCHIVED to R.string.view_archived, ParcelView.ALL to R.string.w_parcels_filterAll)
            views.forEachIndexed { i, (v, label) ->
                SegmentedButton(view == v, {
                    view = v
                    // Delivered parcels start with the latest delivery, the others with the latest change.
                    sort = if (v == ParcelView.DELIVERED) ParcelSort.EXPECTED else ParcelSort.UPDATED
                }, SegmentedButtonDefaults.itemShape(i, views.size)) {
                    Text(stringResource(label), maxLines = 1)
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceMenu(
                stringResource(R.string.sort_by),
                ParcelSort.entries.map { it to stringResource(parcelSortLabel(it)) }, sort,
            ) { sort = it }
            val carriers = inView.orEmpty().map { it.carrier }.distinct().sortedBy { book.name(it) }
            ChoiceMenu(
                stringResource(R.string.w_parcels_carrier),
                listOf<Pair<String?, String>>(null to stringResource(R.string.w_parcels_allCarriers)) + carriers.map { it to book.name(it) }, carrier,
            ) { carrier = it }
        }
        PullToRefreshBox(
            isRefreshing = sync == SyncState.Running,
            onRefresh = { app.repo.syncNow() },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                shown == null || (shown.isEmpty() && rows.isNullOrEmpty() && lastSync == null) ->
                    LazyColumn(Modifier.fillMaxSize()) { items(6) { SkeletonRow() } }
                shown.isEmpty() -> EmptyState(
                    Icons.Filled.ShoppingCart,
                    if (q.isEmpty()) stringResource(R.string.empty_parcels) else stringResource(R.string.empty_search, query.trim()),
                    if (q.isEmpty()) stringResource(R.string.empty_parcels_hint) else "",
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                    items(shown, key = { it.id }) { p ->
                        ParcelRowView(app, p, p.id == selected, p.id in pending, shared, Modifier.animateItem()) { onSelect(p.id) }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.search)) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton({ onChange("") }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear_search)) }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp),
    )
}

@Composable
fun ParcelRowView(app: App, p: Parcel, selected: Boolean, pending: Boolean, shared: SharedScope?, modifier: Modifier, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
    val zone = ZoneId.systemDefault()
    val locale = Locale.getDefault()
    val sub = if (p.delivered) {
        formatDate(p.deliveredAt, zone, locale)?.let { stringResource(R.string.delivered_on, it) }
    } else {
        expectedText(expectedOf(p.expectedDays, p.expectedFrom, p.expectedTo, LocalDate.now(zone), zone, locale))
    }
    androidx.compose.material3.Surface(color = bg, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ParcelPicture(app, p, Modifier.size(64.dp).sharedPicture(p.id, shared))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    // As the web's card: the carrier's own words, else carrier and number; then the ETA.
                    listOfNotNull(p.rawStatus ?: "${LocalCarriers.current.name(p.carrier)} · ${p.trackingNumber}", p.live?.stopsAway?.takeIf { !p.delivered }?.let { stopsAway(it, p.live?.stopsMore == true) } ?: sub).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(parcelLook(p.status))
                    if (pending) PendingMarker(Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

fun parcelSortLabel(s: ParcelSort): Int = when (s) {
    ParcelSort.UPDATED -> R.string.w_parcels_columnUpdated
    ParcelSort.NAME -> R.string.w_parcels_columnParcel
    ParcelSort.STATUS -> R.string.w_parcels_columnStatus
    ParcelSort.EXPECTED -> R.string.w_parcels_columnEta
    ParcelSort.CARRIER -> R.string.w_parcels_columnCarrier
}

/** A chip that opens a menu of choices (sort order, carrier filter). */
@Composable
fun <T> ChoiceMenu(title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        androidx.compose.material3.AssistChip(
            onClick = { open = true },
            label = { Text("$title: ${options.firstOrNull { it.first == selected }?.second.orEmpty()}", maxLines = 1) },
        )
        androidx.compose.material3.DropdownMenu(open, { open = false }) {
            options.forEach { (value, label) ->
                androidx.compose.material3.DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}
