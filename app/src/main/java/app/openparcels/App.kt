package app.openparcels

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.time.Instant

/** The app's single objects: the offline copy, the login and the server client. */
class App : Application(), SingletonImageLoader.Factory {
    lateinit var db: CacheDb
    lateinit var tokens: TokenManager
    lateinit var api: Api
    lateinit var repo: Repository
    lateinit var online: Connectivity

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
            },
        )
        signedInState.value = tokens.current() != null
        api = Api(http, tokens)
        repo = Repository(api, db.dao())
        online = Connectivity(this) { SyncWorker.runNow(this) }
        if (signedInState.value) SyncWorker.schedule(this)
    }

    fun onSignedIn(credentials: Credentials) {
        tokens.signIn(credentials)
        loginEndedState.value = LoginEnd.NONE
        prefs(this).edit { putString(KEY_SERVER, credentials.server) }
        signedInState.value = true
        SyncWorker.schedule(this)
        SyncWorker.runNow(this)
    }

    /** Ends the login on the server when reachable, then forgets the tokens and the offline copy. */
    suspend fun signOut() {
        val creds = tokens.current()
        if (creds != null && !creds.anonymous) {
            try {
                Api.Logins.logout(api.http, creds.server, creds.refreshToken)
            } catch (_: IOException) {
                // Offline: the login ends by itself after 30 days without a refresh.
            }
        }
        tokens.signOut()
        SyncWorker.cancel(this)
        db.dao().clearAll()
        SingletonImageLoader.get(this).let { loader ->
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
        }
        signedInState.value = false
    }

    /** Pictures go through Coil with the bearer header and stay on disk for offline use. */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val pictures = Api.client().newBuilder().addInterceptor { chain ->
            val token = runBlocking { runCatching { tokens.accessToken() }.getOrNull() }
            val request = chain.request().newBuilder()
            if (token != null) request.header("Authorization", "Bearer $token")
            chain.proceed(request.build())
        }.build()
        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { pictures })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("pictures")).maxSizeBytes(200L * 1024 * 1024).build() }
            .build()
    }

    companion object {
        const val KEY_SERVER = "server"
        fun prefs(context: Context) = context.getSharedPreferences("app", MODE_PRIVATE)
        fun of(context: Context) = context.applicationContext as App
    }
}

enum class LoginEnd { NONE, ENDED, PASSWORD_NOW_NEEDED }

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Failed(val offline: Boolean) : SyncState
}

/** Fills the offline copy from the server. One sync at a time. */
class Repository(private val api: Api, private val dao: CacheDao) {
    private val mutex = Mutex()
    private val stateFlow = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = stateFlow.asStateFlow()
    val lastSync = dao.meta(META_LAST_SYNC)

    suspend fun syncAll(): Boolean = mutex.withLock {
        stateFlow.value = SyncState.Running
        try {
            val parcels = api.parcels()
            val orders = api.orders()
            dao.replaceParcels(parcels.map { it.toRow(full = false) })
            dao.replaceOrders(orders.map { it.toRow() })
            dao.putMeta(MetaRow(META_LAST_SYNC, Instant.now().toString()))
            stateFlow.value = SyncState.Idle
            true
        } catch (e: IOException) {
            stateFlow.value = SyncState.Failed(offline = e !is HttpException)
            false
        }
    }

    /** Fetches one parcel's full history into the copy; offline the cached one stays. */
    suspend fun refreshParcel(id: String) {
        try {
            dao.upsertParcels(listOf(api.parcel(id).toRow(full = true)))
        } catch (_: IOException) {
            // Shown from the offline copy.
        }
    }

    private companion object {
        const val META_LAST_SYNC = "last_sync"
    }
}

/** Whether the device has a validated network; a sync runs as soon as one comes back. */
class Connectivity(context: Context, private val onBack: () -> Unit) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val state = MutableStateFlow(isOnline())
    val online: StateFlow<Boolean> = state.asStateFlow()

    init {
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val now = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val was = state.value
                state.value = now
                if (now && !was) onBack()
            }

            override fun onLost(network: Network) {
                state.value = isOnline()
            }
        })
    }

    private fun isOnline(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
