package app.openparcels

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveStreamTest {
    private suspend fun parse(text: String): List<Triple<String?, String, String>> {
        val lines = text.split("\n").iterator()
        val out = mutableListOf<Triple<String?, String, String>>()
        LiveStream.readEvents({ if (lines.hasNext()) lines.next() else null }) { id, type, data -> out += Triple(id, type, data) }
        return out
    }

    @Test
    fun readsServerSentEventsAsTheServerWritesThem() = runTest {
        val events = parse(
            "retry: 5000\n\nid: 7\nevent: ready\ndata: {\"seq\":7}\n\n: comment\nevent: ping\ndata: {}\n\n" +
                "id: 8\nevent: parcel.updated\ndata: {\"parcel\":{\"id\":\"p1\"}}\n\n",
        )
        assertEquals(
            listOf(Triple("7", "ready", "{\"seq\":7}"), Triple(null, "ping", "{}"), Triple("8", "parcel.updated", "{\"parcel\":{\"id\":\"p1\"}}")),
            events,
        )
    }

    @Test
    fun aPositionNeedsItsParcelAndCoordinates() {
        val p = LiveStream.position("{\"parcel_id\":\"p1\",\"latitude\":48.1,\"longitude\":11.5,\"accuracy\":null,\"position_at\":null,\"stops_away\":4}")
        assertEquals(LivePosition("p1", 48.1, 11.5, 4, null), p)
        assertNull(LiveStream.position("{\"parcel_id\":\"p1\",\"latitude\":null,\"longitude\":11.5}"))
        val fast = LiveStream.position("{\"parcel_id\":\"p1\",\"latitude\":48.1,\"longitude\":11.5,\"position_at\":null,\"stops_away\":4,\"speed_kmh\":95}")
        assertEquals(95, fast?.speedKmh)
        val near = LiveStream.position("{\"parcel_id\":\"p1\",\"latitude\":48.1,\"longitude\":11.5,\"home_km\":0.68}")
        assertEquals(0.68, near?.homeKm)
        // Far away some carriers only give a lower bound: "more than 10 stops".
        val far = LiveStream.position("{\"parcel_id\":\"p1\",\"latitude\":48.1,\"longitude\":11.5,\"stops_away\":10,\"stops_more\":true}")
        assertEquals(true, far?.stopsMore)
        assertEquals(false, p?.stopsMore)
    }
}
