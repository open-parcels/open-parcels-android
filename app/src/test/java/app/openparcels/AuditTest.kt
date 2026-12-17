package app.openparcels

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AuditTest {
    @Test
    fun queueParksAChangeAfterRepeatedFailures() {
        val change = Change.ParcelLabel("p1", "x")
        assertEquals(Outcome.RETRY_LATER, outcomeOf(change, HttpException(500, "internal")))
        assertEquals(Outcome.RETRY_LATER, outcomeOf(change, HttpException(403, "forbidden")))
        assertEquals(Outcome.RETRY_LATER, outcomeOf(change, HttpException(429, "")))
        assertEquals(Outcome.DROP, outcomeOf(change, HttpException(422, "invalid_request")))
        assertEquals(Outcome.STOP, outcomeOf(change, IOException("offline")))
        // Applied (2xx) but unreadable: sent, never resent and never blocking the queue.
        assertEquals(Outcome.SENT, outcomeOf(change, UnexpectedAnswerException(IllegalArgumentException("x"))))
        assertEquals(Outcome.SENT, outcomeOf(Change.DeleteParcel("p1"), HttpException(404, "not_found")))
        var row = change.toPending()
        repeat(MAX_ATTEMPTS - 1) { row = afterFailure(row, "internal") }
        assertFalse(row.parked)
        row = afterFailure(row, "internal")
        assertTrue(row.parked)
        assertEquals("internal", row.lastError)
    }

    @Test
    fun serverPathsResolveBelowTheBasePathWithTheirQuery() {
        assertEquals("https://h/api/v1/carriers/dhl/logo?v=3", resolveServerUrl("https://h", "/api/v1/carriers/dhl/logo?v=3"))
        assertEquals("https://h/parcels/api/v1/themes/x/files/p.png?v=1", resolveServerUrl("https://h/parcels", "/api/v1/themes/x/files/p.png?v=1"))
        assertEquals("https://h/parcels/img/ab.jpg", resolveServerUrl("https://h/parcels/", "/img/ab.jpg"))
        // Pictures only through the server: another host's address is dropped, the server's own kept.
        assertNull(resolveServerUrl("https://h", "https://cdn.example/x.png"))
        assertEquals("https://h/sub/img/a.jpg", resolveServerUrl("https://h/sub", "https://h/sub/img/a.jpg"))
        assertNull(resolveServerUrl("https://h/sub", "http://h/sub/img/a.jpg"))
        assertNull(resolveServerUrl("https://h", null))
        val book = CarrierBook(mapOf("dhl" to CarrierInfo("dhl", "DHL", "/api/v1/carriers/dhl/logo?v=7")), "https://h/sub")
        assertEquals("https://h/sub/api/v1/carriers/dhl/logo?v=7", book.logoUrl("dhl"))
        assertTrue(isServerUrl("https://h/sub", "https://h/sub/img/a.jpg".toHttpUrl()))
        assertFalse(isServerUrl("https://h/sub", "https://other/img/a.jpg".toHttpUrl()))
        assertFalse(isServerUrl("https://h/sub", "http://h/sub/img/a.jpg".toHttpUrl()))
    }

    @Test
    fun errorCodesMapToTheWebsTexts() {
        assertEquals(R.string.w_errors_byCode_duplicate, errorRes("duplicate"))
        assertEquals(R.string.w_errors_byCode_admin_required, errorRes("admin_required"))
        assertNull(errorRes("something_new"))
        assertEquals(R.string.error_password, signInError(HttpException(401, "wrong_password")).res)
        val other = signInError(HttpException(403, "forbidden", "No."))
        assertNull(other.res)
        assertEquals("forbidden", other.code)
        assertEquals("No.", other.message)
        assertEquals(R.string.error_unreachable, signInError(IOException("x")).res)
    }

    @Test
    fun syncStateNeverStaysRunning() = runTest {
        val state = MutableStateFlow<SyncState>(SyncState.Idle)
        assertTrue(trackSync(state) { })
        assertEquals(SyncState.Idle, state.value)
        assertFalse(trackSync(state) { throw IOException("down") })
        assertEquals(SyncState.Failed(offline = true), state.value)
        assertFalse(trackSync(state) { throw IllegalStateException("database") })
        assertEquals(SyncState.Failed(offline = false), state.value)
        // An answer the app cannot read is not "offline": the app needs an update.
        assertFalse(trackSync(state) { throw UnexpectedAnswerException(IllegalArgumentException("new field type")) })
        assertEquals(SyncState.Failed(offline = false, outdated = Outdated.APP), state.value)
        assertFalse(trackSync(state) { throw ServerOutdatedException("1.9.0") })
        assertEquals(SyncState.Failed(offline = false, outdated = Outdated.SERVER), state.value)
        val job = async { trackSync(state) { awaitCancellation() } }
        yield()
        assertEquals(SyncState.Running, state.value)
        job.cancel()
        try {
            job.await()
        } catch (_: CancellationException) {
        }
        assertEquals(SyncState.Failed(offline = true), state.value)
    }

    @Test
    fun listParcelsKeepAFetchedDetail() {
        val detail = Parcel(
            id = "p", carrier = "dhl", trackingNumber = "1", updatedAt = "a",
            timeline = listOf(TimelineEntry("2026-12-01T00:00:00Z", "tracking", text = "Sorted")),
            courierTrack = listOf(TrackPoint("2026-12-01T00:00:00Z", 1.0, 2.0)),
        )
        val old = detail.toRow(full = true)
        val same = mergeListParcel(old, detail.copy(timeline = emptyList(), courierTrack = emptyList()))
        assertTrue(same.full)
        assertEquals("Sorted", same.parcel().timeline.single().text)
        val changed = mergeListParcel(old, detail.copy(updatedAt = "b", timeline = emptyList(), courierTrack = emptyList()))
        assertFalse(changed.full)
        assertEquals(1, changed.parcel().courierTrack.size)
    }

    @Test
    fun clearedLabelsAndAutomaticArchiving() {
        val p = Parcel(id = "p", carrier = "dhl", trackingNumber = "123", label = "Old", displayName = "Old", items = listOf(Item("Socks")))
        assertEquals("123", applyTo(p, Change.ParcelLabel("p", null)).title)
        assertEquals("Socks", applyTo(p, Change.ParcelLabel("p", null), labelMode = "items").title)
        val o = Order(
            id = "o", shop = "s", orderNumber = "1", archived = true, archiveMode = "archived",
            parcels = listOf(OrderParcel("x", "dhl", "1", archivedAt = null)),
        )
        val automatic = applyTo(o, Change.OrderArchived("o", null))
        assertEquals("automatic", automatic.archiveMode)
        assertFalse(automatic.archived)
        assertEquals("kept", applyTo(o, Change.OrderArchived("o", false)).archiveMode)
    }

    @Test
    fun decimalCommasAndEnumTitles() {
        assertEquals(3.5, parseNumber("3,5")!!, 0.0)
        val schema = unwrapSchema(
            ApiJson.parseToJsonElement("""{"anyOf":[{"const":"de_post","title":"Deutsche Post"},{"const":"dhl"}]}""") as kotlinx.serialization.json.JsonObject,
        )
        assertEquals("Deutsche Post", enumTitle(schema, "de_post"))
        assertEquals("Dhl", enumTitle(schema, "dhl"))
        assertEquals("3.0 GB", bytes(3_000_000_000L).replace(',', '.'))
    }

    @Test
    fun pushRegistrationOutcomes() {
        assertEquals(PushRegistration.REGISTERED, pushOutcome(null))
        assertEquals(PushRegistration.FAILED, pushOutcome(HttpException(404, "not_found")))
        assertEquals(PushRegistration.FULL, pushOutcome(HttpException(409, "too_many_push_endpoints")))
        assertEquals(PushRegistration.FAILED, pushOutcome(IOException("x")))
    }

    @Test
    fun ordersSortByTheirLifecycle() {
        val list = listOf("delivered", "ordered", "cancelled", "shipped").map { Order(id = it, shop = "s", orderNumber = it, status = it) }
        assertEquals(listOf("ordered", "shipped", "delivered", "cancelled"), sortOrders(list, OrderSort.STATUS).map { it.id })
    }

    @Test
    fun installRequestsAsTheWebSendsThem() {
        val item = ApiJson.parseToJsonElement(
            """{"repository":"https://g/r","tier":"verified","commit":"abc","version":"1.0","update":{"version":"1.1","commit":"def"}}""",
        )
        assertEquals(InstallRequest("https://g/r", "abc", "verified"), installFromRegistry(item))
        assertEquals(InstallRequest("https://g/r", "def", "verified"), installUpdate(item))
        val custom = ApiJson.parseToJsonElement("""{"repository":"https://g/r","tier":"custom","update":{"commit":"x"}}""")
        assertEquals("url", installUpdate(custom)!!.source)
    }

    @Test
    fun anEndedLoginKeepsTheQueueForTheSameServerAndRole() {
        val ended = Credentials("https://p.example", "admin", "old", "", "r-old", "login-1")
        val owner = App.cacheOwner(ended)
        // Signing in again (new tokens, a trailing slash) keeps the copy and the unsent changes.
        assertFalse(App.dropsCopy(owner, ended.copy(server = "https://p.example/", accessToken = "new", refreshToken = "r-new", loginId = "login-2")))
        assertFalse(App.dropsCopy(null, ended))
        // Another role or another server must not see them.
        assertTrue(App.dropsCopy(owner, ended.copy(role = "reader")))
        assertTrue(App.dropsCopy(owner, ended.copy(server = "https://other.example")))
        assertTrue(App.dropsCopy(owner, anonymousCredentials("https://p.example")))
    }

    @Test
    fun approvalPollsFollowTheServersWaitAndStopOnRefusals() {
        val i = 5_000L
        assertEquals(i, nextPollDelayMs(null, i))
        assertEquals(30_000L, nextPollDelayMs(HttpException(429, "sign_in_poll_too_soon", retryAfterSeconds = 30), i))
        assertEquals(i, nextPollDelayMs(HttpException(429, "sign_in_poll_too_soon"), i))
        assertEquals(120_000L, nextPollDelayMs(HttpException(429, "sign_in_captcha", retryAfterSeconds = 120), i))
        assertEquals(2 * i, nextPollDelayMs(HttpException(503, "sign_in_unavailable"), i))
        assertEquals(2 * i, nextPollDelayMs(IOException("offline"), i))
        assertNull(nextPollDelayMs(HttpException(410, "sign_in_expired"), i))
    }

    @Test
    fun carrierSignInPagesMustBeHttps() {
        assertTrue(isSignInPage("https://login.example/authorize?x=1"))
        assertFalse(isSignInPage("http://login.example/"))
        assertFalse(isSignInPage("javascript:alert(1)"))
        assertFalse(isSignInPage("file:///sdcard/x.html"))
        assertFalse(isSignInPage(null))
    }

    @Test
    fun anOlderServerIsRefused() {
        // The version comes from the unauthenticated session answer, before any password is sent.
        val session = ApiJson.decodeFromString(SessionInfo.serializer(), """{"authenticated":false,"reader_required":true,"version":"1.9.0"}""")
        assertTrue(serverOlderThan(session.version))
        assertFalse(serverOlderThan("2.0.0", "2.0.0"))
        assertFalse(serverOlderThan("2.0.1", "2.0.0"))
        assertFalse(serverOlderThan("v2.1.0", "2.0.0"))
        assertFalse(serverOlderThan("10.0.0", "9.9.9"))
        assertTrue(serverOlderThan("1.9.9", "2.0.0"))
        assertTrue(serverOlderThan("2.0.0-dev.3", "2.0.0"))
        assertTrue(serverOlderThan("2.0.0-dev.3", "2.0.0-dev.10"))
        assertFalse(serverOlderThan("2.0.0-dev.10", "2.0.0-dev.3"))
        assertFalse(serverOlderThan("2.0.0", "2.0.0-dev.3"))
        assertTrue(serverOlderThan("", "2.0.0"))
        assertTrue(serverOlderThan("two", "2.0.0"))
    }

    @Test
    fun plainHttpOnlyForPrivateHosts() {
        listOf(
            "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.2.11", "127.0.0.1", "169.254.1.1", "100.64.0.1",
            "100.127.255.254", "::1", "fe80::1", "fd7a:115c:a1e0::1", "nas", "localhost", "nas.local", "box.lan",
            "nas.home.arpa", "srv.internal", "nas.tail1234.ts.net", "NAS.LAN.",
        ).forEach { assertTrue(it, isPrivateHost(it)) }
        listOf(
            "8.8.8.8", "172.32.0.1", "192.169.0.1", "100.128.0.1", "100.63.0.1", "2001:db8::1", "parcels.example.com",
            "evil.lan.example.com", "ts.net.example",
        ).forEach { assertFalse(it, isPrivateHost(it)) }
        assertTrue(cleartextAllowed("https://parcels.example.com/".toHttpUrl()))
        assertTrue(cleartextAllowed("http://192.168.2.11:8080/".toHttpUrl()))
        assertFalse(cleartextAllowed("http://parcels.example.com/".toHttpUrl()))
    }
}
