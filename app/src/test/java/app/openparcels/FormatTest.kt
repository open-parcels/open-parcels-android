package app.openparcels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class FormatTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 10)

    @Test
    fun expectedRelativeDays() {
        assertEquals(Expected.Today, expectedOf(DayRange("2026-12-10", "2026-12-10"), null, null, today, zone, Locale.ENGLISH))
        assertEquals(Expected.Tomorrow, expectedOf(DayRange("2026-12-11", "2026-12-11"), null, null, today, zone, Locale.ENGLISH))
        assertEquals(Expected.On("Mon, 14 Dec"), expectedOf(DayRange("2026-12-14", "2026-12-14"), null, null, today, zone, Locale.ENGLISH))
        assertEquals(
            Expected.Between("Fri, 11 Dec", "Mon, 14 Dec"),
            expectedOf(DayRange("2026-12-11", "2026-12-14"), null, null, today, zone, Locale.ENGLISH),
        )
    }

    @Test
    fun expectedFromInstantsUsesLocalZone() {
        // 23:30 UTC on the 10th is already the 11th in Berlin.
        assertEquals(Expected.Tomorrow, expectedOf(null, "2026-12-10T23:30:00Z", null, today, zone, Locale.ENGLISH))
        assertNull(expectedOf(null, null, null, today, zone, Locale.ENGLISH))
    }

    @Test
    fun dateTimesAndMoney() {
        assertEquals("Dec 10, 2026", formatDate("2026-12-10T12:00:00Z", zone, Locale.US))
        assertNull(formatDateTime("not a date", zone, Locale.US))
        assertEquals("€49.90", formatMoney(49.9, "EUR", Locale.UK))
    }

    @Test
    fun journeySteps() {
        assertEquals(0, journeyStep("registered"))
        assertEquals(2, journeyStep("at_pickup_point"))
        assertEquals(3, journeyStep("delivered"))
        assertEquals(-1, journeyStep("problem"))
    }
}
