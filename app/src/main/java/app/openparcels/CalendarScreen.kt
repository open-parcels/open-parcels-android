package app.openparcels

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

@Serializable
data class CalendarEntry(
    val uid: String,
    @SerialName("parcel_id") val parcelId: String? = null,
    @SerialName("return_id") val returnId: String? = null,
    @SerialName("order_id") val orderId: String? = null,
    val title: String,
    val carrier: String = "",
    @SerialName("tracking_number") val trackingNumber: String = "",
    val status: String = "",
    val kind: String,
    val start: String? = null,
    val end: String? = null,
    @SerialName("all_day") val allDay: Boolean = false,
    @SerialName("start_date") val startDate: String? = null,
    @SerialName("end_date") val endDate: String? = null,
    val late: Boolean = false,
)

/** The local days an entry covers (all-day end dates are exclusive). */
fun daysOf(e: CalendarEntry, zone: ZoneId): List<LocalDate> {
    val first = parseDay(e.startDate ?: e.start, zone) ?: return emptyList()
    val last = if (e.allDay && e.endDate != null) {
        (parseDay(e.endDate, zone) ?: first.plusDays(1)).minusDays(1)
    } else {
        parseDay(e.end, zone) ?: first
    }
    return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(maxOf(first, last)) }.take(62).toList()
}

enum class CalView { MONTH, WEEK, LIST }

/** Expected deliveries, deliveries and return deadlines, as the web's calendar (month, week, list). */
@Composable
fun CalendarScreen(app: App, onParcel: (String) -> Unit, onOrder: (String) -> Unit) {
    val zone = ZoneId.systemDefault()
    var month by rememberSaveable { mutableStateOf(YearMonth.now(zone).toString()) }
    var view by rememberSaveable { mutableStateOf(CalView.MONTH) }
    var selected by rememberSaveable { mutableStateOf(LocalDate.now(zone).toString()) }
    val ym = YearMonth.parse(month)
    val key = "calendar:$month"
    val cached by remember(key) { app.repo.cached(key) }.collectAsStateWithLifecycle(null)
    LaunchedEffect(key) {
        try {
            val from = ym.atDay(1).minusDays(7).atStartOfDay(zone).toInstant().toString()
            val to = ym.atEndOfMonth().plusDays(8).atStartOfDay(zone).toInstant().toString()
            app.repo.store(key, app.api.json("api/v1/calendar", mapOf("from" to from, "to" to to)).toString())
        } catch (_: IOException) {
            // Offline: the last copy of this month.
        }
    }
    val entries = remember(cached) {
        cached?.let { runCatching { ApiJson.decodeFromString(ListSerializer(CalendarEntry.serializer()), it) }.getOrNull() }.orEmpty()
    }
    val byDay = remember(entries) { entries.flatMap { e -> daysOf(e, zone).map { it to e } }.groupBy({ it.first }, { it.second }) }
    val open: (CalendarEntry) -> Unit = { e -> e.parcelId?.let(onParcel) ?: e.orderId?.let(onOrder) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 900.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PageTitle(stringResource(R.string.w_calendar_title)) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ month = ym.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous)) }
                    Text(
                        ym.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())),
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                    )
                    OutlinedButton({ month = YearMonth.now(zone).toString(); selected = LocalDate.now(zone).toString() }) { Text(stringResource(R.string.today)) }
                    IconButton({ month = ym.plusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next)) }
                }
            }
            item {
                val views = listOf(CalView.MONTH to R.string.cal_month, CalView.WEEK to R.string.cal_week, CalView.LIST to R.string.cal_list)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    views.forEachIndexed { i, (v, label) ->
                        SegmentedButton(view == v, { view = v }, SegmentedButtonDefaults.itemShape(i, views.size)) { Text(stringResource(label)) }
                    }
                }
            }
            when (view) {
                CalView.MONTH -> {
                    item { MonthGrid(ym, byDay, LocalDate.parse(selected)) { selected = it.toString() } }
                    val day = LocalDate.parse(selected)
                    item { DayTitle(day) }
                    val list = byDay[day].orEmpty()
                    if (list.isEmpty()) item { Text(stringResource(R.string.cal_nothing), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(list, key = { "m-" + it.uid }) { EntryCard(it, open) }
                }
                CalView.WEEK -> {
                    val start = LocalDate.parse(selected).with(TemporalAdjusters.previousOrSame(WeekFields.of(Locale.getDefault()).firstDayOfWeek))
                    item {
                        Row {
                            IconButton({ selected = start.minusWeeks(1).toString(); month = YearMonth.from(start.minusWeeks(1)).toString() }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous))
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton({ selected = start.plusWeeks(1).toString(); month = YearMonth.from(start.plusWeeks(1)).toString() }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next))
                            }
                        }
                    }
                    for (i in 0..6) {
                        val day = start.plusDays(i.toLong())
                        item(key = "wd-$day") { DayTitle(day) }
                        items(byDay[day].orEmpty(), key = { "w-$day-" + it.uid }) { EntryCard(it, open) }
                    }
                }
                CalView.LIST -> {
                    val days = byDay.keys.filter { YearMonth.from(it) == ym }.sorted()
                    if (days.isEmpty()) item { EmptyState(Icons.Filled.DateRange, stringResource(R.string.cal_nothing), "", Modifier.heightIn(max = 320.dp)) }
                    days.forEach { day ->
                        item(key = "ld-$day") { DayTitle(day) }
                        items(byDay[day].orEmpty(), key = { "l-$day-" + it.uid }) { EntryCard(it, open) }
                    }
                }
            }
            item { FeedCard(app) }
        }
    }
}

@Composable
private fun DayTitle(day: LocalDate) {
    Text(
        DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()).format(day),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun MonthGrid(ym: YearMonth, byDay: Map<LocalDate, List<CalendarEntry>>, selected: LocalDate, onPick: (LocalDate) -> Unit) {
    val first = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    val start = ym.atDay(1).with(TemporalAdjusters.previousOrSame(first))
    val today = LocalDate.now()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            for (i in 0..6) {
                Text(
                    DayOfWeek.of(((first.value - 1 + i) % 7) + 1).getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        for (w in 0..5) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in 0..6) {
                    val day = start.plusDays((w * 7 + d).toLong())
                    val inMonth = YearMonth.from(day) == ym
                    val list = byDay[day].orEmpty()
                    val bg = when {
                        day == selected -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                    Column(
                        Modifier.weight(1f).aspectRatio(0.9f).clip(RoundedCornerShape(10.dp)).background(bg)
                            .let { if (day == today) it.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)) else it }
                            .clickable { onPick(day) }.padding(4.dp),
                    ) {
                        Text(
                            day.dayOfMonth.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (inMonth) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            list.take(4).forEach { e -> Box(Modifier.size(7.dp).clip(CircleShape).background(entryColor(e))) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun entryColor(e: CalendarEntry) = when (e.kind) {
    "delivered" -> LocalStatusColors.current.onGood
    "return_by" -> MaterialTheme.colorScheme.tertiary
    else -> if (e.late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
}

@Composable
private fun EntryCard(e: CalendarEntry, onOpen: (CalendarEntry) -> Unit) {
    val carriers = LocalCarriers.current
    val zone = ZoneId.systemDefault()
    Card(Modifier.fillMaxWidth().clickable { onOpen(e) }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(entryColor(e)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val title = if (e.kind == "return_by") stringResource(R.string.w_calendar_returnBy, e.title) else e.title
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                val time = if (e.allDay) null else listOfNotNull(formatTime(e.start, zone, Locale.getDefault()), formatTime(e.end, zone, Locale.getDefault())).distinct().joinToString("–")
                Text(
                    listOfNotNull(carriers.name(e.carrier).takeIf { e.carrier.isNotEmpty() }, e.trackingNumber.takeIf { it.isNotEmpty() }, time?.takeIf { it.isNotEmpty() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The secret ICS feed (admin): create or replace it and open it in a calendar app. */
@Composable
private fun FeedCard(app: App) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    val editable = remember { canEdit(app.tokens.current()) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.cal_feed), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.cal_feed_hint), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(
                {
                    scope.launch {
                        try {
                            val answer = app.api.write("POST", "api/v1/calendar/feed", buildJsonObject { }.toString())
                            val path = (answer as? kotlinx.serialization.json.JsonObject)?.get("path")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                            val https = path?.let { app.api.absolute(it) } ?: return@launch
                            val webcal = https.replaceFirst(Regex("^https?://"), "webcal://")
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, webcal.toUri()), null))
                        } catch (_: IOException) {
                            error = true
                        } catch (_: android.content.ActivityNotFoundException) {
                            error = true
                        }
                    }
                },
                enabled = editable,
            ) { Text(stringResource(R.string.cal_subscribe)) }
            if (!editable) ReadOnlyNote()
            if (error) Text(stringResource(R.string.cal_feed_failed), color = MaterialTheme.colorScheme.error)
        }
    }
}
