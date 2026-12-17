package app.openparcels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DeltaSyncTest {
    /** A page as the server's `GET /api/v1/sync` answers it (made-up values). */
    private val page = """
        {"cursor":"42","more":true,
         "parcels":[{"id":"p1","carrier":"dhl","tracking_number":"N1","status":"in_transit","updated_at":"2026-12-01T10:00:00Z",
                     "transport":"unknown","connections":[]}],
         "events":[{"id":"7","parcel_id":"p1","timestamp":"2026-12-01T09:00:00Z","status":null,"raw_status":"Sorted",
                    "location":"Hub","latitude":null,"longitude":null,"approximate":false,"connection_id":null,
                    "provider":null,"updated_at":"2026-12-01T09:00:01Z"}],
         "orders":[],"returns":[],"connections":[{"id":"c1","provider":"x"}],
         "deleted":[{"type":"event","id":"3"},{"type":"parcel","id":"p9"},{"type":"connection","id":"c2"},{"type":"return","id":"r1"}]}
    """.trimIndent()

    @Test
    fun decodesTheServersSyncPage() {
        val p = ApiJson.decodeFromString(SyncPage.serializer(), page)
        assertEquals("42", p.cursor)
        assertTrue(p.more)
        assertEquals(listOf("p1"), p.parcels.map { it.id })
        assertEquals(listOf("3"), p.gone(SyncEntity.EVENT))
        assertEquals(listOf("p9"), p.gone(SyncEntity.PARCEL))
        assertEquals(listOf("r1"), p.gone(SyncEntity.RETURN))
        val row = p.events.single().toRow()
        assertEquals("p1", row.parcelId)
        // A null status from the server becomes "unknown", as in a parcel's history.
        assertEquals(HistoryEvent("2026-12-01T09:00:00Z", "unknown", "Sorted", "Hub"), historyOf(listOf(row)).single())
    }

    @Test
    fun historyIsOldestFirstThenById() {
        val rows = listOf(
            event("10", "2026-12-02T00:00:00Z"),
            event("9", "2026-12-01T00:00:00Z"),
            event("2", "2026-12-02T00:00:00Z"),
        )
        assertEquals(listOf("9", "2", "10"), historyOf(rows).map { it.rawStatus })
    }

    @Test
    fun aFetchedDetailStaysOnlyWhileNothingChanged() {
        val detailHistory = listOf(HistoryEvent("2026-12-01T09:00:00Z", rawStatus = "with distance", homeKm = 3.0))
        val timeline = listOf(TimelineEntry("2026-12-01T09:00:00Z", "tracking"))
        val detail = parcel("2026-12-01T10:00:00Z").copy(history = detailHistory, timeline = timeline)
        val old = detail.toRow(full = true)
        val scans = listOf(HistoryEvent("2026-12-01T09:00:00Z", rawStatus = "from sync"))

        // Unchanged parcel, unchanged scans (e.g. only a connection changed): still the detail.
        val same = mergeSyncedParcel(old, parcel("2026-12-01T10:00:00Z"), scans, eventsChanged = false)
        assertTrue(same.full)
        assertEquals(detailHistory, same.parcel().history)
        assertEquals(timeline, same.parcel().timeline)

        // A scan changed: the history comes from the stored scans and the page refetches.
        val newScan = mergeSyncedParcel(old, parcel("2026-12-01T10:00:00Z"), scans, eventsChanged = true)
        assertFalse(newScan.full)
        assertEquals(scans, newScan.parcel().history)
        assertEquals(timeline, newScan.parcel().timeline)

        // The parcel changed: the same.
        val changed = mergeSyncedParcel(old, parcel("2026-12-01T11:00:00Z"), scans, eventsChanged = false)
        assertFalse(changed.full)
        assertEquals(scans, changed.parcel().history)

        // A parcel new to the copy.
        val fresh = mergeSyncedParcel(null, parcel("2026-12-01T10:00:00Z"), scans, eventsChanged = true)
        assertFalse(fresh.full)
        assertEquals(scans, fresh.parcel().history)
    }

    @Test
    fun returnsAreReplacedByIdAndDeletedOnesGo() {
        val a = OrderReturn("a", status = "requested", createdAt = "2026-12-01")
        val b = OrderReturn("b", status = "requested", createdAt = "2026-12-03")
        val c = OrderReturn("c", status = "requested", createdAt = "2026-12-02")
        val merged = mergeReturns(listOf(a, b), listOf(c, a.copy(status = "received")), gone = listOf("b"))
        assertEquals(listOf("c", "a"), merged.map { it.id })
        assertEquals("received", merged.last().status)
        assertEquals(emptyList<OrderReturn>(), decodeReturns("not json"))
        assertEquals(listOf("c", "a"), decodeReturns(ApiJson.encodeToString(ReturnsSerializer, merged)).map { it.id })
    }

    @Test
    fun aReturnNotHandedInByItsDayReadsExpired() {
        val today = LocalDate.parse("2026-12-17")
        assertEquals("expired", OrderReturn("a", status = "requested", returnBy = "2026-12-16").presented(today).status)
        assertEquals("label_created", OrderReturn("a", status = "label_created", returnBy = "2026-12-17").presented(today).status)
        assertEquals("received", OrderReturn("a", status = "received", returnBy = "2026-12-01").presented(today).status)
        assertEquals("requested", OrderReturn("a", status = "requested").presented(today).status)
    }

    @Test
    fun aMergedParcelsDeletionNamesTheParcelItBecame() {
        assertEquals("p1" to "p2", LiveStream.mergedInto("""{"parcel":{"id":"p1"},"merged_into":"p2"}"""))
        assertNull(LiveStream.mergedInto("""{"parcel":{"id":"p1"}}"""))
        assertNull(LiveStream.mergedInto("not json"))
    }

    private fun parcel(updatedAt: String) = Parcel(id = "p1", carrier = "dhl", trackingNumber = "N1", updatedAt = updatedAt)

    private fun event(id: String, at: String) = SyncEvent(id, "p1", at, rawStatus = id).toRow()
}
