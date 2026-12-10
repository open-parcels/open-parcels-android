package app.openparcels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class EditsTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")
    private val parcel = Parcel(
        id = "p1", carrier = "dhl", trackingNumber = "123456", status = "in_transit",
        carrierStatus = "in_transit", displayName = "Shoes",
    )

    @Test
    fun bodiesMatchTheApi() {
        assertEquals("""{"label":null}""", requestBody(Change.ParcelLabel("p1", null)))
        assertEquals("""{"archived":true}""", requestBody(Change.ParcelArchived("p1", true)))
        assertEquals("""{"manual_status":"delivered"}""", requestBody(Change.ParcelManualStatus("p1", "delivered")))
        assertEquals("""{"archived":false}""", requestBody(Change.OrderArchived("o1", false)))
        assertEquals(
            """{"tracking_number":"AB1234","carrier":"dhl","label":null}""",
            requestBody(Change.AddParcel("local-1", "AB1234", "dhl", null)),
        )
    }

    @Test
    fun optimisticParcelChanges() {
        val renamed = applyTo(parcel, Change.ParcelLabel("p1", "Boots"))
        assertEquals("Boots", renamed.title)
        val archived = applyTo(parcel, Change.ParcelArchived("p1", true), now)
        assertEquals(now.toString(), archived.archivedAt)
        assertNull(applyTo(archived, Change.ParcelArchived("p1", false)).archivedAt)
        val delivered = applyTo(parcel, Change.ParcelManualStatus("p1", "delivered"))
        assertTrue(delivered.delivered)
        val back = applyTo(delivered, Change.ParcelManualStatus("p1", null))
        assertEquals("in_transit", back.status)
        assertFalse(back.delivered)
    }

    @Test
    fun queueOverlaysAFetchedList() {
        val queue = listOf(
            Change.ParcelLabel("p1", "Boots"),
            Change.AddParcel("local-9", "ZZ9999", null, "New"),
            Change.ParcelLabel("local-9", "Newer"),
        )
        val shown = overlayParcels(listOf(parcel), queue)
        assertEquals(listOf("Boots", "Newer"), shown.map { it.title })
        assertTrue(isLocalId(shown[1].id))
    }

    @Test
    fun changesSurviveTheQueueTable() {
        val c: Change = Change.ParcelManualStatus("p1", null)
        assertEquals(c, c.toPending().change())
        assertEquals("p1", c.toPending().target)
    }

    @Test
    fun onlyAdminsEdit() {
        val admin = Credentials("https://s/", "admin", "a", "", "r", "l")
        assertTrue(canEdit(admin))
        assertFalse(canEdit(admin.copy(role = "reader")))
        assertFalse(canEdit(anonymousCredentials("https://s/")))
        assertFalse(canEdit(null))
    }
}
