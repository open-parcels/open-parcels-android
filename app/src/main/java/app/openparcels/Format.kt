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

/** The four steps of a parcel's journey and how far it got; -1 for problems and unknown. */
val JOURNEY = listOf("registered", "in_transit", "out_for_delivery", "delivered")

fun journeyStep(status: String): Int = when (status) {
    "registered" -> 0
    "in_transit", "returning" -> 1
    "out_for_delivery", "at_pickup_point" -> 2
    "delivered" -> 3
    else -> -1
}
