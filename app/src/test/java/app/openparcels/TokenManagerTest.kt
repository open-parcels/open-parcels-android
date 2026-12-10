package app.openparcels

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TokenManagerTest {
    private val now = Instant.parse("2026-12-10T12:00:00Z")

    private class MemoryStorage(var value: Credentials?) : CredentialStorage {
        override fun load() = value
        override fun save(credentials: Credentials) { value = credentials }
        override fun clear() { value = null }
    }

    private fun creds(access: String, refresh: String, expires: Instant) =
        Credentials("https://p.example", "admin", access, expires.toString(), refresh, "login-1")

    private fun issued(n: Int, expires: Instant) = IssuedTokens(
        "access-$n", expires.toString(), "refresh-$n",
        LoginInfo("login-1", "Android", "admin"),
    )

    @Test
    fun validTokenIsUsedWithoutRefresh() = runTest {
        val storage = MemoryStorage(creds("a", "r", now.plusSeconds(600)))
        val manager = TokenManager(storage, { _, _ -> error("no refresh expected") }, { now })
        assertEquals("a", manager.accessToken())
    }

    @Test
    fun concurrentCallersRefreshOnceAndStoreThePair() = runTest {
        val storage = MemoryStorage(creds("old", "r0", now.plusSeconds(30)))
        var calls = 0
        val used = mutableListOf<String>()
        val manager = TokenManager(storage, { _, refresh ->
            calls++
            used += refresh
            delay(10)
            issued(calls, now.plusSeconds(900))
        }, { now })
        val tokens = List(5) { async { manager.accessToken() } }.awaitAll()
        assertEquals(1, calls)
        assertEquals(listOf("r0"), used)
        assertTrue(tokens.all { it == "access-1" })
        assertEquals("refresh-1", storage.value?.refreshToken)
        assertEquals("access-1", storage.value?.accessToken)
    }

    @Test
    fun rejectedTokenRefreshesOnlyIfStillCurrent() = runTest {
        val storage = MemoryStorage(creds("a", "r", now.plusSeconds(600)))
        var calls = 0
        val manager = TokenManager(storage, { _, _ -> calls++; issued(calls, now.plusSeconds(900)) }, { now })
        assertEquals("access-1", manager.afterRejected("a"))
        // A second caller that also saw "a" rejected gets the new token without another refresh.
        assertEquals("access-1", manager.afterRejected("a"))
        assertEquals(1, calls)
    }

    @Test
    fun endedLoginClearsTokens() = runTest {
        val storage = MemoryStorage(creds("a", "r", now.minusSeconds(1)))
        var ended = false
        val manager = TokenManager(storage, { _, _ -> throw LoginEndedException() }, { now }, { anonymous -> ended = !anonymous })
        try {
            manager.accessToken()
        } catch (_: LoginEndedException) {
        }
        assertNull(storage.value)
        assertTrue(ended)
    }

    @Test
    fun networkErrorKeepsTokens() = runTest {
        val storage = MemoryStorage(creds("a", "r", now.minusSeconds(1)))
        val manager = TokenManager(storage, { _, _ -> throw java.io.IOException("offline") }, { now })
        try {
            manager.accessToken()
        } catch (_: java.io.IOException) {
        }
        assertEquals("r", storage.value?.refreshToken)
    }

    @Test
    fun anonymousSendsNoTokenAndNeverRefreshes() = runTest {
        val storage = MemoryStorage(anonymousCredentials("https://p.example/"))
        val manager = TokenManager(storage, { _, _ -> error("no refresh in anonymous mode") }, { now })
        assertNull(manager.accessToken())
        assertTrue(storage.value!!.anonymous)
    }

    @Test
    fun anonymousRefusedEndsWithPasswordNeeded() = runTest {
        val storage = MemoryStorage(anonymousCredentials("https://p.example/"))
        var reason: Boolean? = null
        val manager = TokenManager(storage, { _, _ -> error("no refresh in anonymous mode") }, { now }, { reason = it })
        try {
            manager.afterRejected("")
        } catch (_: LoginEndedException) {
        }
        assertNull(storage.value)
        assertEquals(true, reason)
    }

    @Test
    fun signingInReplacesAnonymousMode() = runTest {
        val storage = MemoryStorage(anonymousCredentials("https://p.example/"))
        val manager = TokenManager(storage, { _, _ -> error("unexpected") }, { now })
        manager.signIn(issued(1, now.plusSeconds(900)).toCredentials("https://p.example/"))
        assertEquals("access-1", manager.accessToken())
    }

    @Test
    fun sessionDecidesTheOffer() {
        val open = ApiJson.decodeFromString(SessionInfo.serializer(),
            """{"authenticated":false,"method":"anonymous","role":"reader","scopes":["read"],"csrf_token":"x","reader_required":false,"setup_required":false,"reader_password_notice":true}""")
        assertTrue(open.openForReading)
        assertTrue(!open.copy(readerRequired = true).openForReading)
    }

    @Test
    fun apiTokenIsUsedAsIsAndNeverRefreshed() = runTest {
        val storage = MemoryStorage(apiTokenCredentials("https://p.example", " opk_abc ", "admin"))
        val manager = TokenManager(storage, { _, _ -> error("no refresh expected") }, { now })
        assertEquals("opk_abc", manager.accessToken())
    }

    @Test
    fun rejectedApiTokenSignsOut() = runTest {
        val storage = MemoryStorage(apiTokenCredentials("https://p.example", "opk_abc", "admin"))
        var ended: Boolean? = null
        val manager = TokenManager(storage, { _, _ -> error("no refresh expected") }, { now }, { ended = it })
        val thrown = runCatching { manager.afterRejected("opk_abc") }.exceptionOrNull()
        assertTrue(thrown is LoginEndedException)
        assertNull(storage.value)
        assertEquals(false, ended)
    }

    @Test
    fun onlyOpkTextIsAnApiToken() {
        assertTrue(isApiToken("  opk_123"))
        assertTrue(!isApiToken("hunter2"))
    }
}
