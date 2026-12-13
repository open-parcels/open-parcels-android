package app.openparcels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MappingTest {
    @Test
    fun parcelFromServerJson() {
        val json = """
            {"carrier":"dhl","tracking_number":"00340434","sender":null,"receiver":null,"status":"in_transit",
             "raw_status":"x","delivered":false,"delivered_at":null,"expected_from":null,"expected_to":null,
             "expected_days":{"from":"2026-12-11","to":"2026-12-11"},"pickup":false,"pickup_point":null,
             "delivery_photo":null,"history":[],"url":"https://dhl.example/t","id":"5b0c","direction":"receiving",
             "label":null,"display_name":"Shoes","manual_status":null,"archived_at":null,
             "items":[{"title":"Shoe","image_url":null,"url":null,"quantity":2,"price":49.9,"currency":"EUR"}],
             "live":null,"location":null,"last_scan":null,"orders":[{"shop":"Shop","order_number":"1","items":[],"id":"o1"}],
             "connections":[],"lookup":{"state":"found"},"first_seen_at":"2026-12-01T00:00:00Z",
             "updated_at":"2026-12-09T10:00:00Z","some_future_field":42,
             "timeline":[{"at":"2026-12-09T10:00:00Z","kind":"tracking","status":"in_transit","text":"Sorted"}]}
        """.trimIndent()
        val p = ApiJson.decodeFromString(Parcel.serializer(), json)
        assertEquals("Shoes", p.title)
        assertEquals(DayRange("2026-12-11", "2026-12-11"), p.expectedDays)
        assertEquals(2, p.items.single().quantity)
        assertEquals("o1", p.orders.single().id)
        assertTrue(p.active)
        assertEquals("Sorted", timelineOf(p).single().text)
        // Round trip through the offline copy.
        assertEquals(p, p.toRow(full = true).parcel())
    }

    @Test
    fun sourcesAndScanProviders() {
        // Decision record 0008: every source with its tick, answer and lead; scans name their source.
        val json = """
            {"id":"p","carrier":"","tracking_number":"1","status":"in_transit",
             "connections":[
               {"connection_id":"c1","provider":"dhl","label":"DHL","kind":"tracking","role":"tracking",
                "last_seen_at":"2026-12-09T10:00:00Z","ignored":false,"answer":"found","answered_at":"2026-12-09T10:00:00Z","next_ask_at":"2026-12-09T11:00:00Z","lead":true},
               {"connection_id":"c2","provider":"seventeen","label":"17TRACK","kind":"tracking","role":"tracking",
                "last_seen_at":"2026-12-09T10:00:00Z","ignored":true,"answer":null,"answered_at":null,"lead":false}],
             "history":[{"timestamp":"2026-12-08T10:00:00Z","status":"in_transit","raw_status":"Old","provider":"seventeen","connection_id":"c2"}],
             "timeline":[{"at":"2026-12-09T10:00:00Z","kind":"tracking","status":"in_transit","text":"Sorted","provider":"dhl"}]}
        """.trimIndent()
        val p = ApiJson.decodeFromString(Parcel.serializer(), json)
        val (lead, other) = p.connections
        assertTrue(lead.lead && !lead.ignored && lead.answer == "found")
        assertTrue(other.ignored && other.answer == null && !other.lead)
        assertEquals("2026-12-09T11:00:00Z", lead.nextAskAt)
        assertEquals(null, other.nextAskAt)
        assertEquals("dhl", timelineOf(p).single().provider)
        assertEquals("seventeen", timelineOf(p.copy(timeline = emptyList())).single().provider)
    }

    @Test
    fun parcelViews() {
        val base = Parcel(id = "1", carrier = "dhl", trackingNumber = "1")
        assertTrue(ParcelView.ACTIVE.matches(base))
        val delivered = base.copy(delivered = true)
        assertTrue(ParcelView.DELIVERED.matches(delivered))
        assertFalse(ParcelView.ACTIVE.matches(delivered))
        val archived = delivered.copy(archivedAt = "2026-12-01T00:00:00Z")
        assertTrue(ParcelView.ARCHIVED.matches(archived))
        assertFalse(ParcelView.DELIVERED.matches(archived))
    }

    @Test
    fun orderViewsFollowTheServer() {
        val o = Order(id = "1", shop = "s", orderNumber = "n", status = "shipped")
        assertTrue(o.inView(OrderView.OPEN))
        assertTrue(o.copy(status = "delivered").inView(OrderView.DELIVERED))
        assertTrue(o.copy(archived = true).inView(OrderView.ARCHIVED))
        assertFalse(o.copy(archived = true).inView(OrderView.OPEN))
    }

    @Test
    fun serverAddresses() {
        assertEquals("https://parcels.example/", normalizeServer("parcels.example/")?.toString())
        assertEquals("http://nas:3000/", normalizeServer(" http://nas:3000 ")?.toString())
        assertEquals("https://h/sub/api/v1/logins", normalizeServer("https://h/sub")!!.api("api/v1/logins").toString())
        assertEquals("https://h/api/v1/logins", normalizeServer("https://h")!!.api("api/v1/logins").toString())
        assertNull(normalizeServer("  "))
    }
}
