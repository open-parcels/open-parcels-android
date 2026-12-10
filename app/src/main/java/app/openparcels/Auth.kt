package app.openparcels

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.IOException
import java.time.Instant

/** One token login: where it lives and its current pair. Saved as one value, so always atomic. */
@Serializable
data class Credentials(
    val server: String,
    val role: String,
    val accessToken: String,
    val accessExpiresAt: String,
    val refreshToken: String,
    val loginId: String,
    /** No login at all: the server lets anyone read (`reader_required` false). No tokens, no refresh. */
    val anonymous: Boolean = false,
    /** An API token (`opk_…`) made in the web UI: never expires here, never refreshed. */
    val apiToken: Boolean = false,
)

/** True for text pasted into the password field that is an API token rather than a password. */
fun isApiToken(text: String) = text.trim().startsWith(API_TOKEN_PREFIX)

const val API_TOKEN_PREFIX = "opk_"

/** A login with an API token, its role as the server reports it. */
fun apiTokenCredentials(server: String, token: String, role: String) = Credentials(
    server = server, role = role, accessToken = token.trim(), accessExpiresAt = "", refreshToken = "", loginId = "", apiToken = true,
)

/** Read-only access to a server that needs no password for reading. */
fun anonymousCredentials(server: String) = Credentials(
    server = server, role = "reader", accessToken = "", accessExpiresAt = "", refreshToken = "", loginId = "", anonymous = true,
)

interface CredentialStorage {
    fun load(): Credentials?
    fun save(credentials: Credentials)
    fun clear()
}

/** The server said the refresh token is no longer valid: the login has ended. */
class LoginEndedException : IOException("login ended")

/** Calls `POST /api/v1/logins/refresh`; throws [LoginEndedException] on 401, IOException otherwise. */
fun interface Refresher {
    suspend fun refresh(server: String, refreshToken: String): IssuedTokens
}

fun IssuedTokens.toCredentials(server: String) = Credentials(
    server = server,
    role = login.role,
    accessToken = accessToken,
    accessExpiresAt = accessExpiresAt,
    refreshToken = refreshToken,
    loginId = login.id,
)

/**
 * Hands out a valid access token. Refresh tokens work only once, so every refresh goes through
 * one mutex and the new pair is stored before anyone may use it.
 */
class TokenManager(
    private val storage: CredentialStorage,
    private val refresher: Refresher,
    private val now: () -> Instant = Instant::now,
    /** Called with true when an anonymous reader was refused (the server now wants a password). */
    private val onLoginEnded: (anonymous: Boolean) -> Unit = {},
) {
    private val mutex = Mutex()

    /** Refresh this long before the access token runs out. */
    private val marginSeconds = 60L

    fun current(): Credentials? = storage.load()

    fun signIn(credentials: Credentials) = storage.save(credentials)

    fun signOut() = storage.clear()

    /** A usable access token, refreshing when it is (nearly) expired. Null when signed out or anonymous. */
    suspend fun accessToken(): String? = mutex.withLock {
        val creds = storage.load() ?: return null
        if (creds.anonymous) return null
        if (creds.apiToken) return creds.accessToken
        if (!expiresSoon(creds.accessExpiresAt)) return creds.accessToken
        refreshLocked(creds).accessToken
    }

    /**
     * The server refused [rejected] (401). Refreshes once unless another caller already did, and
     * returns the token to retry with, or null when signed out.
     */
    suspend fun afterRejected(rejected: String): String? = mutex.withLock {
        val creds = storage.load() ?: return null
        if (creds.anonymous) {
            storage.clear()
            onLoginEnded(true)
            throw LoginEndedException()
        }
        if (creds.accessToken != rejected) return creds.accessToken
        if (creds.apiToken) {
            // Revoked or expired in the web UI; there is nothing to refresh.
            storage.clear()
            onLoginEnded(false)
            throw LoginEndedException()
        }
        refreshLocked(creds).accessToken
    }

    private suspend fun refreshLocked(creds: Credentials): Credentials {
        val issued = try {
            refresher.refresh(creds.server, creds.refreshToken)
        } catch (e: LoginEndedException) {
            storage.clear()
            onLoginEnded(false)
            throw e
        }
        val next = issued.toCredentials(creds.server)
        storage.save(next)
        return next
    }

    private fun expiresSoon(at: String): Boolean {
        val expiry = runCatching { Instant.parse(at) }.getOrNull() ?: return true
        return !now().plusSeconds(marginSeconds).isBefore(expiry)
    }
}
