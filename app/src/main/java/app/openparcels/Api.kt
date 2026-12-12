package app.openparcels

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** An answer other than 2xx; [code] is the server's error code (e.g. `wrong_password`), [serverMessage] its text. */
class HttpException(val status: Int, val code: String, val serverMessage: String? = null) : IOException("HTTP $status $code")

/** Turns what the user typed into the server's base URL, or null when it is not one. */
fun normalizeServer(input: String): HttpUrl? {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val url = withScheme.toHttpUrlOrNull() ?: return null
    if (url.scheme != "https" && url.scheme != "http") return null
    return url.newBuilder().query(null).fragment(null).build()
}

/** The server's base with a trailing slash, so relative paths resolve below its base path. */
fun serverBase(server: String?): HttpUrl? {
    val url = server?.let { normalizeServer(it) } ?: return null
    return if (url.encodedPath.endsWith("/")) url else url.newBuilder().encodedPath(url.encodedPath + "/").build()
}

/**
 * A server-given address (`/api/v1/carriers/dhl/logo?v=3`, `/img/…`) as an absolute URL below the
 * server's base path, query kept; absolute http(s) addresses are returned as they are.
 */
fun resolveServerUrl(server: String?, path: String?): String? {
    if (path.isNullOrBlank()) return null
    path.toHttpUrlOrNull()?.let { return it.toString() }
    return serverBase(server)?.resolve(path.trimStart('/'))?.toString()
}

/** Whether [url] points at the server, so it may carry the bearer token. */
fun isServerUrl(server: String?, url: HttpUrl): Boolean {
    val base = serverBase(server) ?: return false
    return url.scheme == base.scheme && url.host == base.host && url.port == base.port &&
        url.encodedPath.startsWith(base.encodedPath)
}

/** Follows `X-Next-Offset` pages until the last one (no header, an empty page or no progress). */
suspend fun <T> collectPages(fetch: suspend (offset: Int) -> Pair<List<T>, Int?>): List<T> {
    val all = mutableListOf<T>()
    var offset = 0
    repeat(10_000) {
        val (items, next) = fetch(offset)
        all += items
        if (next == null || items.isEmpty() || next <= offset) return all
        offset = next
    }
    return all
}

private val JSON = "application/json".toMediaType()

class Api(val http: OkHttpClient, private val tokens: TokenManager, private val onAnswer: (Boolean) -> Unit = {}) {

    /** The login calls need no token. */
    object Logins {
        suspend fun create(http: OkHttpClient, server: HttpUrl, password: String, name: String, role: String?): IssuedTokens {
            val body = buildJsonObject {
                put("password", password)
                put("name", name)
                if (role != null) put("role", role)
            }.toString()
            return post(http, server.api("api/v1/logins"), body, IssuedTokens.serializer())
        }

        suspend fun refresh(http: OkHttpClient, server: String, refreshToken: String): IssuedTokens {
            val url = (normalizeServer(server) ?: throw LoginEndedException()).api("api/v1/logins/refresh")
            val body = buildJsonObject { put("refresh_token", refreshToken) }.toString()
            try {
                return post(http, url, body, IssuedTokens.serializer())
            } catch (e: HttpException) {
                if (e.status == 401) throw LoginEndedException()
                throw e
            }
        }

        /** `GET /api/v1/session` without credentials: may this server be read without a password? */
        suspend fun session(http: OkHttpClient, server: HttpUrl): SessionInfo = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(server.api("api/v1/session")).build()).execute()
                .use { decode(it, SessionInfo.serializer()) }
        }

        /** `GET /api/v1/session` with an API token: who the token signs in as. */
        suspend fun sessionWith(http: OkHttpClient, server: HttpUrl, token: String): SessionInfo = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(server.api("api/v1/session")).header("Authorization", "Bearer $token").build()
            http.newCall(request).execute().use { decode(it, SessionInfo.serializer()) }
        }

        suspend fun logout(http: OkHttpClient, server: String, refreshToken: String) {
            val url = (normalizeServer(server) ?: throw LoginEndedException()).api("api/v1/logins/logout")
            val body = buildJsonObject { put("refresh_token", refreshToken) }.toString()
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(url).post(body.toRequestBody(JSON)).build()).execute().close()
            }
        }

        private suspend fun <T> post(http: OkHttpClient, url: HttpUrl, body: String, ser: KSerializer<T>): T =
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(url).post(body.toRequestBody(JSON)).build()).execute().use { decode(it, ser) }
            }
    }

    private fun base(): HttpUrl = serverBase(tokens.current()?.server ?: throw LoginEndedException()) ?: throw LoginEndedException()

    /** Every parcel, archived ones and their carrier history included, page by page. */
    suspend fun parcels(): List<Parcel> = paged(
        base().api("api/v1/parcels").newBuilder().addQueryParameter("include_archived", "true")
            .addQueryParameter("include_history", "true").build(),
        Parcel.serializer(), 500,
    )

    suspend fun parcel(id: String): Parcel = get(base().api("api/v1/parcels").newBuilder().addPathSegment(id).build(), Parcel.serializer())

    suspend fun orders(): List<Order> = paged(
        base().api("api/v1/orders").newBuilder().addQueryParameter("view", "all").build(), Order.serializer(), 500,
    )

    suspend fun findParcels(query: String): List<Parcel> = get(
        base().api("api/v1/parcels").newBuilder().addQueryParameter("q", query).addQueryParameter("include_archived", "true").build(),
        ListSerializer(Parcel.serializer()),
    )

    suspend fun patchParcel(id: String, body: String): Parcel =
        send("PATCH", base().api("api/v1/parcels").newBuilder().addPathSegment(id).build(), body, Parcel.serializer())

    suspend fun patchOrder(id: String, body: String): Order =
        send("PATCH", base().api("api/v1/orders").newBuilder().addPathSegment(id).build(), body, Order.serializer())

    suspend fun addParcel(body: String): Parcel = send("POST", base().api("api/v1/parcels"), body, Parcel.serializer())

    /** `PUT /api/v1/push/endpoints/{installation}`: where to ping this device. */
    suspend fun registerPush(installation: String, body: String) {
        send("PUT", base().api("api/v1/push/endpoints").newBuilder().addPathSegment(installation).build(), body, JsonElement.serializer())
    }

    suspend fun unregisterPush(installation: String) {
        send("DELETE", base().api("api/v1/push/endpoints").newBuilder().addPathSegment(installation).build(), null, JsonElement.serializer())
    }

    suspend fun carriers(): List<CarrierInfo> = get(base().api("api/v1/carriers"), ListSerializer(CarrierInfo.serializer()))

    suspend fun mapLayers(): MapLayers = get(base().api("api/v1/map/layers"), MapLayers.serializer())

    suspend fun settings(): AppSettings = get(base().api("api/v1/settings"), AppSettings.serializer())

    /** Any GET answered as raw JSON, for the admin pages that show the server's data as it is. */
    suspend fun json(path: String, query: Map<String, String> = emptyMap()): JsonElement {
        val url = base().api(path).newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return get(url, JsonElement.serializer())
    }

    /** Any write (POST/PUT/PATCH/DELETE) with a JSON body; the answer as raw JSON. */
    suspend fun write(method: String, path: String, body: String? = null): JsonElement =
        send(method, base().api(path), body ?: if (method == "DELETE") null else "{}", JsonElement.serializer())

    /** A server-given path (logo, preview, photo, item picture) as an absolute URL. */
    fun absolute(path: String?): String? = resolveServerUrl(tokens.current()?.server, path)

    fun tileBase(layer: String): String? = serverBase(tokens.current()?.server)?.api("tiles")?.newBuilder()?.addPathSegment(layer)?.build()?.toString()

    fun parcelPictureUrl(id: String): String? =
        serverBase(tokens.current()?.server)?.api("api/v1/parcels")?.newBuilder()?.addPathSegment(id)?.addPathSegment("picture")?.build()?.toString()

    fun orderPictureUrl(id: String): String? =
        serverBase(tokens.current()?.server)?.api("api/v1/orders")?.newBuilder()?.addPathSegment(id)?.addPathSegment("picture")?.build()?.toString()

    private suspend fun <T> get(url: HttpUrl, ser: KSerializer<T>): T = send("GET", url, null, ser)

    private suspend fun <T> paged(url: HttpUrl, ser: KSerializer<T>, pageSize: Int): List<T> = collectPages { offset ->
        val page = url.newBuilder().setQueryParameter("limit", pageSize.toString()).setQueryParameter("offset", offset.toString()).build()
        exchange("GET", page, null) { response ->
            decode(response, ListSerializer(ser)) to response.header("x-next-offset")?.toIntOrNull()
        }
    }

    private suspend fun <T> send(method: String, url: HttpUrl, body: String?, ser: KSerializer<T>): T =
        exchange(method, url, body) { decode(it, ser) }

    /**
     * Opens the server's event stream (`GET /api/v1/events`, server-sent events), resuming after
     * [lastEventId]. The caller reads and closes the response. A 401 refreshes once and retries.
     */
    suspend fun openEvents(lastEventId: String?): Response = withContext(Dispatchers.IO) {
        val url = base().api("api/v1/events")
        val creds = tokens.current() ?: throw LoginEndedException()
        val token = if (creds.anonymous) null else tokens.accessToken() ?: throw LoginEndedException()
        val stream = http.newBuilder().readTimeout(STREAM_READ_TIMEOUT_S, TimeUnit.SECONDS).build()
        fun request(t: String?) = authed(url, t, "GET", null).newBuilder()
            .header("Accept", "text/event-stream")
            .apply { if (lastEventId != null) header("Last-Event-ID", lastEventId) }
            .build()
        val first = stream.newCall(request(token)).execute()
        if (first.code != 401) return@withContext first
        first.close()
        val retry = tokens.afterRejected(token.orEmpty()) ?: throw LoginEndedException()
        stream.newCall(request(retry)).execute()
    }

    /** One request with the current token; a 401 refreshes once and retries. */
    private suspend fun <R> exchange(method: String, url: HttpUrl, body: String?, handle: (Response) -> R): R = withContext(Dispatchers.IO) {
        val creds = tokens.current() ?: throw LoginEndedException()
        val token = if (creds.anonymous) null else tokens.accessToken() ?: throw LoginEndedException()
        val first = call(authed(url, token, method, body))
        if (first.code != 401) return@withContext first.use(handle)
        first.close()
        // Anonymous: afterRejected ends the "login" and throws, back to the sign-in screen.
        val retry = tokens.afterRejected(token.orEmpty()) ?: throw LoginEndedException()
        call(authed(url, retry, method, body)).use(handle)
    }

    /** Executes and reports whether the server answered at all (the app's idea of "online"). */
    private fun call(request: Request): Response = try {
        http.newCall(request).execute().also { onAnswer(true) }
    } catch (e: IOException) {
        onAnswer(false)
        throw e
    }

    private fun authed(url: HttpUrl, token: String?, method: String, body: String?): Request {
        val builder = Request.Builder().url(url).method(method, body?.toRequestBody(JSON))
        if (token != null) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }

    companion object {
        /** The server pings every 25 s; a silent minute means the stream is dead. */
        private const val STREAM_READ_TIMEOUT_S = 70L

        fun client(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

private fun <T> decode(response: Response, ser: KSerializer<T>): T {
    // 204 and other empty answers decode as JSON null (only JsonElement callers expect them).
    val text = response.body?.string().orEmpty().ifBlank { "null" }
    if (!response.isSuccessful) {
        val error = runCatching { ApiJson.decodeFromString(ApiError.serializer(), text) }.getOrNull()
        throw HttpException(response.code, error?.error.orEmpty(), error?.message)
    }
    return try {
        ApiJson.decodeFromString(ser, text)
    } catch (e: kotlinx.serialization.SerializationException) {
        throw IOException("unexpected answer", e)
    }
}

/** [path] below the server's base, keeping a base path such as `/parcels`. For fixed paths only. */
fun HttpUrl.api(path: String): HttpUrl = newBuilder().addPathSegments(path).build()
