package app.openparcels

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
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

/** An answer other than 2xx; [code] is the server's error code (e.g. `wrong_password`). */
class HttpException(val status: Int, val code: String) : IOException("HTTP $status $code")

/** Turns what the user typed into the server's base URL, or null when it is not one. */
fun normalizeServer(input: String): HttpUrl? {
    val trimmed = input.trim().trimEnd('/')
    if (trimmed.isEmpty()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val url = withScheme.toHttpUrlOrNull() ?: return null
    return url.newBuilder().query(null).fragment(null).build()
}

private val JSON = "application/json".toMediaType()

class Api(val http: OkHttpClient, private val tokens: TokenManager) {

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

    private fun base(): HttpUrl = normalizeServer(tokens.current()?.server ?: throw LoginEndedException())
        ?: throw LoginEndedException()

    suspend fun parcels(): List<Parcel> = get(
        base().newBuilder().addPathSegments("api/v1/parcels")
            .addQueryParameter("include_archived", "true").addQueryParameter("limit", "1000").build(),
        ListSerializer(Parcel.serializer()),
    )

    suspend fun parcel(id: String): Parcel =
        get(base().newBuilder().addPathSegments("api/v1/parcels").addPathSegment(id).build(), Parcel.serializer())

    suspend fun orders(): List<Order> = get(
        base().newBuilder().addPathSegments("api/v1/orders")
            .addQueryParameter("view", "all").addQueryParameter("limit", "500").build(),
        ListSerializer(Order.serializer()),
    )

    suspend fun patchParcel(id: String, body: String): Parcel =
        send("PATCH", base().newBuilder().addPathSegments("api/v1/parcels").addPathSegment(id).build(), body, Parcel.serializer())

    suspend fun patchOrder(id: String, body: String): Order =
        send("PATCH", base().newBuilder().addPathSegments("api/v1/orders").addPathSegment(id).build(), body, Order.serializer())

    suspend fun addParcel(body: String): Parcel =
        send("POST", base().api("api/v1/parcels"), body, Parcel.serializer())

    /** Proposed server endpoint for UnifiedPush (see README, "Push"); 404 until the server has it. */
    suspend fun registerPush(body: String) {
        send("PUT", base().api("api/v1/push/endpoint"), body, kotlinx.serialization.json.JsonElement.serializer())
    }

    suspend fun unregisterPush() {
        send("DELETE", base().api("api/v1/push/endpoint"), null, kotlinx.serialization.json.JsonElement.serializer())
    }

    suspend fun carriers(): List<CarrierInfo> = get(base().api("api/v1/carriers"), ListSerializer(CarrierInfo.serializer()))

    suspend fun mapLayers(): MapLayers = get(base().api("api/v1/map/layers"), MapLayers.serializer())

    suspend fun settings(): AppSettings = get(base().api("api/v1/settings"), AppSettings.serializer())

    /** Any GET answered as raw JSON, for the admin pages that show the server's data as it is. */
    suspend fun json(path: String, query: Map<String, String> = emptyMap()): kotlinx.serialization.json.JsonElement {
        val url = base().api(path).newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return get(url, kotlinx.serialization.json.JsonElement.serializer())
    }

    /** Any write (POST/PUT/PATCH/DELETE) with a JSON body; the answer as raw JSON. */
    suspend fun write(method: String, path: String, body: String? = null): kotlinx.serialization.json.JsonElement =
        send(method, base().api(path), body ?: if (method == "DELETE") null else "{}", kotlinx.serialization.json.JsonElement.serializer())

    fun absolute(path: String): String? = tokens.current()?.server?.let { normalizeServer(it) }?.api(path.trimStart('/'))?.toString()

    fun tileBase(layer: String): String? = absolute("tiles/$layer")

    fun parcelPictureUrl(id: String): String? =
        tokens.current()?.server?.let { normalizeServer(it) }?.newBuilder()
            ?.addPathSegments("api/v1/parcels")?.addPathSegment(id)?.addPathSegment("picture")?.build()?.toString()

    fun orderPictureUrl(id: String): String? =
        tokens.current()?.server?.let { normalizeServer(it) }?.newBuilder()
            ?.addPathSegments("api/v1/orders")?.addPathSegment(id)?.addPathSegment("picture")?.build()?.toString()

    private suspend fun <T> get(url: HttpUrl, ser: KSerializer<T>): T = send("GET", url, null, ser)

    private suspend fun <T> send(method: String, url: HttpUrl, body: String?, ser: KSerializer<T>): T = withContext(Dispatchers.IO) {
        val creds = tokens.current() ?: throw LoginEndedException()
        val token = if (creds.anonymous) null else tokens.accessToken() ?: throw LoginEndedException()
        val first = http.newCall(authed(url, token, method, body)).execute()
        if (first.code != 401) return@withContext first.use { decode(it, ser) }
        first.close()
        // Anonymous: afterRejected ends the "login" and throws, back to the sign-in screen.
        val retry = tokens.afterRejected(token.orEmpty()) ?: throw LoginEndedException()
        http.newCall(authed(url, retry, method, body)).execute().use { decode(it, ser) }
    }

    private fun authed(url: HttpUrl, token: String?, method: String, body: String?): Request {
        val builder = Request.Builder().url(url).method(method, body?.toRequestBody(JSON))
        if (token != null) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }

    companion object {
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
        val code = runCatching { ApiJson.decodeFromString(ApiError.serializer(), text).error }.getOrDefault("")
        throw HttpException(response.code, code)
    }
    return try {
        ApiJson.decodeFromString(ser, text)
    } catch (e: kotlinx.serialization.SerializationException) {
        throw IOException("unexpected answer", e)
    }
}

/** [path] below the server's base, keeping a base path such as `/parcels`. */
fun HttpUrl.api(path: String): HttpUrl = newBuilder().addPathSegments(path).build()
