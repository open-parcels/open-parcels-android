package app.openparcels

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.webkit.CookieManager
import androidx.core.content.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/** The app's single objects: the offline copy, the login and the server client. */
class App : Application(), SingletonImageLoader.Factory {
    lateinit var db: CacheDb
    lateinit var tokens: TokenManager
    lateinit var api: Api
    lateinit var repo: Repository
    lateinit var online: Connectivity
    lateinit var live: LiveStream

    /** Work that must finish even when its screen goes away (sign-out, edits, syncs). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True while a login exists; false after sign-out or when the server ended the login. */
    private val signedInState = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = signedInState.asStateFlow()

    /** The server ended the login (e.g. its refresh token was used twice): say so at sign-in. */
    private val loginEndedState = MutableStateFlow(LoginEnd.NONE)
    val loginEnded: StateFlow<LoginEnd> = loginEndedState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        val http = Api.client()
        db = CacheDb.open(this)
        tokens = TokenManager(
            storage = TokenStore(this),
            refresher = { server, refresh -> Api.Logins.refresh(http, server, refresh) },
            onLoginEnded = { anonymous ->
                loginEndedState.value = if (anonymous) LoginEnd.PASSWORD_NOW_NEEDED else LoginEnd.ENDED
                signedInState.value = false
                // The copy and the unsent changes stay: signing in again to the same server with
                // the same role sends them. Another server or role drops them (`onSignedIn`).
            },
        )
        signedInState.value = tokens.current() != null
        AppTheme.load(this)
        MapPrefs.load(this)
        Push.load(this)
        online = Connectivity(this) { SyncWorker.runNow(this) }
        api = Api(http, tokens) { answered -> online.serverAnswered(answered) }
        repo = Repository(api, db, scope) { SyncWorker.runNow(this) }
        live = LiveStream(api, repo, scope)
        if (signedInState.value) {
            SyncWorker.schedule(this)
            Push.reoffer(this)
        }
    }

    fun onSignedIn(credentials: Credentials) {
        val drop = dropsCopy(prefs(this).getString(KEY_CACHE_OWNER, null), credentials)
        val owner = cacheOwner(credentials)
        tokens.signIn(credentials)
        loginEndedState.value = LoginEnd.NONE
        prefs(this).edit {
            putString(KEY_SERVER, credentials.server)
            putString(KEY_CACHE_OWNER, owner)
        }
        scope.launch {
            // Another server (or another kind of login): its data must not mix with the old copy.
            if (drop) forgetLocalData()
            signedInState.value = true
            SyncWorker.schedule(this@App)
            SyncWorker.runNow(this@App)
            Push.reoffer(this@App)
        }
    }

    /** Signs out in the app's scope: local data first, then the server's login when reachable. */
    fun signOut() {
        val creds = tokens.current()
        scope.launch {
            Push.unregister(this@App)
            tokens.signOut()
            SyncWorker.cancel(this@App)
            forgetLocalData()
            signedInState.value = false
            // An API token stays valid until revoked in the web UI; only logins end here.
            if (creds != null && !creds.anonymous && !creds.apiToken) {
                try {
                    Api.Logins.logout(api.http, creds.server, creds.refreshToken)
                } catch (_: IOException) {
                    // Offline: the login ends by itself after 30 days without a refresh.
                }
            }
        }
    }

    /** The offline copy, the queue, pictures and sign-in cookies of carrier pages. */
    suspend fun forgetLocalData() {
        repo.clear()
        SingletonImageLoader.get(this).let { loader ->
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        kotlinx.coroutines.withContext(Dispatchers.Main) {
            CookieManager.getInstance().removeAllCookies(null)
        }
    }

    /** Pictures go through Coil (disk-cached for offline use); only the server's get the bearer header. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val pictures = Api.client().newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val server = tokens.current()?.server
            if (!isServerUrl(server, request.url)) return@addInterceptor chain.proceed(request)
            val token = runBlocking { runCatching { tokens.accessToken() }.getOrNull() }
            chain.proceed(if (token != null) request.newBuilder().header("Authorization", "Bearer $token").build() else request)
        }.build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { pictures })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("pictures")).maxSizeBytes(200L * 1024 * 1024).build() }
            .build()
    }

    companion object {
        const val KEY_SERVER = "server"
        private const val KEY_CACHE_OWNER = "cache_owner"
        fun prefs(context: Context) = context.getSharedPreferences("app", MODE_PRIVATE)
        fun of(context: Context) = context.applicationContext as App

        /** Whose data the offline copy holds: the server and whether it is an anonymous reader. */
        fun cacheOwner(c: Credentials): String =
            (c.server.toHttpUrlOrNull()?.toString() ?: c.server) + if (c.anonymous) "#anonymous" else "#${c.role}"

        /**
         * Whether signing in with [next] must drop the copy and the unsent changes of [previousOwner]:
         * only for another server or role. A login that merely ended keeps both for the next one.
         */
        fun dropsCopy(previousOwner: String?, next: Credentials): Boolean = previousOwner != null && previousOwner != cacheOwner(next)
    }
}

enum class LoginEnd { NONE, ENDED, PASSWORD_NOW_NEEDED }

/**
 * "Online" means the server answers, not that Android found the internet: a LAN-only server
 * without internet must work. A network appearing triggers a sync; the requests themselves
 * report whether the server answered.
 */
class Connectivity(context: Context, private val onBack: () -> Unit) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(cm.activeNetwork != null)
    val online: StateFlow<Boolean> = state.asStateFlow()

    init {
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                state.value = true
                onBack()
            }

            override fun onLost(network: Network) {
                state.value = cm.activeNetwork != null && cm.activeNetwork != network
            }
        })
    }

    /** Every request reports here: an answer means online, a failed connection offline. */
    fun serverAnswered(answered: Boolean) {
        if (answered && !state.value) {
            state.value = true
        } else if (!answered) {
            state.value = false
        }
    }
}
