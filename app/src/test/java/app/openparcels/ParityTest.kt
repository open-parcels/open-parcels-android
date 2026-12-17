package app.openparcels

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ParityTest {
    private fun p(id: String, status: String = "in_transit", name: String = id, updated: String = "2026-12-01T00:00:00Z", day: String? = null) =
        Parcel(id = id, carrier = "dhl", trackingNumber = id, status = status, displayName = name, updatedAt = updated, expectedDays = day?.let { DayRange(it, it) })

    @Test
    fun parcelSorting() {
        val list = listOf(p("a", "delivered", "Zebra", "2026-12-03T00:00:00Z", "2026-12-20"), p("b", "problem", "apple", "2026-12-01T00:00:00Z"), p("c", "out_for_delivery", "Mango", "2026-12-02T00:00:00Z", "2026-12-11"))
        assertEquals(listOf("a", "c", "b"), sortParcels(list, ParcelSort.UPDATED).map { it.id })
        assertEquals(listOf("b", "c", "a"), sortParcels(list, ParcelSort.NAME).map { it.id })
        assertEquals(listOf("b", "c", "a"), sortParcels(list, ParcelSort.STATUS).map { it.id })
        assertEquals(listOf("c", "a", "b"), sortParcels(list, ParcelSort.EXPECTED).map { it.id })
    }

    @Test
    fun deliveredViewLatestDeliveryFirst() {
        val done = { id: String, at: String? -> p(id, "delivered").copy(delivered = true, deliveredAt = at) }
        val list = listOf(done("old", "2026-12-01T10:00:00Z"), done("none", null), done("new", "2026-12-15T10:00:00Z"))
        assertEquals(listOf("new", "old", "none"), sortParcels(list, ParcelSort.EXPECTED, newestFirst = true).map { it.id })
    }

    @Test
    fun orderSortingAndViews() {
        val o = Order(id = "1", shop = "s", orderNumber = "1", total = Money(5.0, "EUR"), returnUntil = "2026-12-20")
        val list = listOf(o, o.copy(id = "2", total = Money(50.0, "EUR"), returnUntil = null))
        assertEquals(listOf("2", "1"), sortOrders(list, OrderSort.TOTAL).map { it.id })
        assertEquals(listOf("1", "2"), sortOrders(list, OrderSort.RETURN_UNTIL).map { it.id })
        assertTrue(o.inView(OrderView.ALL))
        assertTrue(ParcelView.ALL.matches(p("x")))
    }

    @Test
    fun deletesAndArchiveModes() {
        val queue = listOf(Change.DeleteParcel("a"), Change.DeleteOrder("o"))
        assertEquals(listOf("b"), overlayParcels(listOf(p("a"), p("b")), queue).map { it.id })
        assertEquals(emptyList<Order>(), overlayOrders(listOf(Order(id = "o", shop = "s", orderNumber = "1")), queue))
        assertEquals("""{"archived":null}""", requestBody(Change.OrderArchived("o", null)))
    }

    @Test
    fun returnViewsAndColours() {
        assertTrue(returnInView("requested", "open"))
        assertFalse(returnInView("refunded", "open"))
        assertTrue(returnInView("expired", "closed"))
        assertEquals("delivered", returnColourStatus("refunded"))
    }

    @Test
    fun calendarDays() {
        val zone = ZoneId.of("Europe/Berlin")
        val allDay = CalendarEntry(uid = "1", title = "x", kind = "return_by", allDay = true, startDate = "2026-12-10", endDate = "2026-12-12")
        assertEquals(listOf(LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 11)), daysOf(allDay, zone))
        val timed = CalendarEntry(uid = "2", title = "y", kind = "expected", start = "2026-12-10T08:00:00Z", end = "2026-12-10T10:00:00Z")
        assertEquals(listOf(LocalDate.of(2026, 12, 10)), daysOf(timed, zone))
    }

    @Test
    fun schemaForms() {
        val schema = ApiJson.parseToJsonElement(
            """{"type":"object","required":["user"],"properties":{"user":{"type":"string"},"apiKey":{"type":["string","null"]},
               "postalCode":{"type":"string"},"days":{"type":"integer","default":7},"on":{"type":"boolean"},"tags":{"type":"array","items":{"type":"string"}},
               "mode":{"anyOf":[{"const":"a"},{"const":"b"}]}}}""",
        )
        val fields = fieldsOf(schema)
        assertEquals(listOf("user", "apiKey", "postalCode", "days", "on", "tags", "mode"), fields.map { it.name })
        assertTrue(isSecretField("apiKey"))
        assertFalse(isSecretField("postalCode"))
        val values = initialValues(fields, null).toMutableMap()
        assertEquals("7", values["days"])
        values["user"] = "me"; values["on"] = "true"; values["tags"] = "x\ny"; values["mode"] = "b"
        val json = formJson(fields, values) as JsonObject
        assertEquals("""{"user":"me","days":7,"on":true,"tags":["x","y"],"mode":"b"}""", json.toString())
    }

    @Test
    fun namesAndColours() {
        assertEquals("Dhl Deutsche Post", readableId("dhl_deutsche_post"))
        val book = CarrierBook(mapOf("dhl" to CarrierInfo("dhl", "DHL", "/api/v1/carriers/dhl/logo", listOf("dhl_de"))), "https://p.example/")
        assertEquals("DHL", book.name("dhl_de"))
        assertEquals("https://p.example/api/v1/carriers/dhl/logo", book.logoUrl("dhl"))
        assertEquals(0xFF4F46E5.toInt(), AppTheme.parseCss("#4f46e5")!!.value.shr(32).toInt())
        assertNull(AppTheme.parseCss("rgb(1 2 3)"))
        assertEquals("GP", initials("Global Parcel"))
    }

    @Test
    fun checkNowAnswer() {
        val r = ApiJson.parseToJsonElement("""{"checking":["dhl"],"recent":[],"waiting":["dpd"]}""")
        assertEquals("Asking DHL\nWait dpd", checkAnswer(r, "Asking %s", "Recent %s", "Wait %s", "Nothing") { if (it == "dhl") "DHL" else it })
        assertEquals("Nothing", checkAnswer(ApiJson.parseToJsonElement("""{"checking":[],"recent":[],"waiting":[]}"""), "a %s", "b %s", "c %s", "Nothing"))
    }
}
