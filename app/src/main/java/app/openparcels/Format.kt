package app.openparcels

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** When a parcel is expected, relative to today where that reads better. */
sealed interface Expected {
    data object Today : Expected
    data object Tomorrow : Expected
    data class On(val day: String) : Expected
    data class Between(val from: String, val to: String) : Expected
}

private fun dayFormat(locale: Locale) = DateTimeFormatter.ofPattern("EEE, d MMM", locale)

fun parseDay(value: String?, zone: ZoneId): LocalDate? {
    if (value.isNullOrBlank()) return null
    runCatching { return LocalDate.parse(value) }
    return runCatching { Instant.parse(value).atZone(zone).toLocalDate() }.getOrNull()
}

/** From `expected_days` (local dates), else `expected_from`/`expected_to` (instants). */
fun expectedOf(days: DayRange?, from: String?, to: String?, today: LocalDate, zone: ZoneId, locale: Locale): Expected? {
    val start = parseDay(days?.from ?: from, zone) ?: parseDay(to, zone) ?: return null
    val end = parseDay(days?.to ?: to, zone) ?: start
    val fmt = dayFormat(locale)
    if (end.isAfter(start)) return Expected.Between(start.format(fmt), end.format(fmt))
    return when (start) {
        today -> Expected.Today
        today.plusDays(1) -> Expected.Tomorrow
        else -> Expected.On(start.format(fmt))
    }
}

/** A server timestamp in the device's zone and locale, e.g. "10 Dec 2026, 14:05". */
fun formatDateTime(value: String?, zone: ZoneId, locale: Locale): String? {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return null
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(locale).withZone(zone).format(instant)
}

fun formatDate(value: String?, zone: ZoneId, locale: Locale): String? {
    val day = parseDay(value, zone) ?: return null
    return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day)
}

fun formatMoney(amount: Double, currency: String, locale: Locale): String = runCatching {
    java.text.NumberFormat.getCurrencyInstance(locale).apply {
        this.currency = java.util.Currency.getInstance(currency)
    }.format(amount)
}.getOrDefault(String.format(locale, "%.2f %s", amount, currency))

/** How far a parcel got on its four steps (registered, on its way, out for delivery, delivered); -1 for problems and unknown. */
fun journeyStep(status: String): Int = when (status) {
    "registered" -> 0
    "in_transit", "returning" -> 1
    "out_for_delivery", "at_pickup_point" -> 2
    "delivered" -> 3
    else -> -1
}

fun formatTime(value: String?, zone: ZoneId, locale: Locale): String? {
    val instant = runCatching { Instant.parse(value) }.getOrNull() ?: return null
    return DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(instant)
}

/** "Thu 11 Dec, 10:00–12:00" or across days "Thu 11 Dec 10:00 – Fri 12 Dec 12:00". */
fun formatWindow(from: String, to: String, zone: ZoneId, locale: Locale): String {
    val a = runCatching { Instant.parse(from).atZone(zone) }.getOrNull() ?: return from
    val b = runCatching { Instant.parse(to).atZone(zone) }.getOrNull() ?: return formatDateTime(from, zone, locale) ?: from
    val day = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    return if (a.toLocalDate() == b.toLocalDate()) "${a.format(day)}, ${a.format(time)}–${b.format(time)}"
    else "${a.format(day)} ${a.format(time)} – ${b.format(day)} ${b.format(time)}"
}

/** "1 h 30 min", "45 min", "2 d 3 h". */
fun formatDuration(minutes: Int): String {
    val d = minutes / 1440
    val h = (minutes % 1440) / 60
    val m = minutes % 60
    return listOfNotNull(d.takeIf { it > 0 }?.let { "$it d" }, h.takeIf { it > 0 }?.let { "$it h" },
        m.takeIf { it > 0 || (d == 0 && h == 0) }?.let { "$it min" }).joinToString(" ")
}

fun formatDistance(km: Double, locale: Locale): String =
    if (km < 1) "${(km * 1000).toInt()} m" else String.format(locale, if (km < 10) "%.1f km" else "%.0f km", km)

/** A speed such as "95 km/h". */
fun formatSpeed(kmh: Int, locale: Locale): String = String.format(locale, "%d km/h", kmh)

/** A web message with several counts, kept in ICU form (see scripts/web-strings.py). */
@androidx.compose.runtime.Composable
fun icuString(id: Int, vararg args: Pair<String, Any>): String {
    val pattern = androidx.compose.ui.res.stringResource(id)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return android.icu.text.MessageFormat(pattern, locale).format(mapOf(*args))
}
