package io.github.loque036.mirilla

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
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

/** Something Mirilla or the network refused. [code] names a text, see errorText. */
class Refused(val code: String) : IOException(code)

@Serializable
data class Info(val video: String = "", val audio: String = "", val width: Int = 0, val height: Int = 0)

@Serializable
data class Camera(
    val id: String,
    val name: String,
    val placeId: String = "",
    val tz: String = "UTC",
    val online: Boolean = true,
    val hasSub: Boolean = false,
    val info: Info = Info(),
    val shape: String = "",
    val fit: String = "",
    val moving: Boolean = false,
    val talk: Boolean = false,
    val record: Boolean = false,
    val always: Boolean = false,
) {
    /** Width divided by height, as the camera sends it. */
    val ownShape get() = if (info.width > 0 && info.height > 0) info.width.toFloat() / info.height else 16f / 9

    /** The same, as it should be shown. */
    val shownShape
        get() = when (shape) {
            "16:9" -> 16f / 9
            "4:3" -> 4f / 3
            else -> ownShape
        }
}

@Serializable
data class Place(val id: String, val name: String, val tz: String = "UTC")

@Serializable
data class Home(
    val now: Long = 0,
    val cameras: List<Camera> = emptyList(),
    val places: List<Place> = emptyList(),
    val admin: Boolean = false,
    val recordings: Boolean = false,
    /** Which Mirilla this is. Empty before 0.5.0. */
    val version: String = "",
)

@Serializable
data class Ring(val type: String, val camera: String, val name: String, val at: Long)

val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

/** The addresses somebody may mean, best first. */
fun addressesFor(typed: String): List<HttpUrl> {
    val text = typed.trim().trimEnd('/')
    if (text.isEmpty() || text.any { it.isWhitespace() }) return emptyList()
    val all = if ("://" in text) listOf(text) else listOf("https://$text", "http://$text")
    return all.mapNotNull { it.toHttpUrlOrNull() }
        .map { it.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build() }
}

/** One Mirilla, and who is logged in to it. The login only ever goes to [base]. */
class Server(val base: HttpUrl, val token: String) {
    fun request(path: String): Request.Builder = Request.Builder()
        .url(base.newBuilder().encodedPath("/api/").addEncodedPathSegments(path.substringBefore('?')).encodedQuery(path.substringAfter('?', "").ifEmpty { null }).build())
        .apply { if (token.isNotEmpty()) header("Cookie", "$COOKIE=$token") }

    suspend fun get(path: String): String = send(request(path).build()).first

    suspend fun home(): Home = json.decodeFromString(get("cameras"))

    /** What happened on a day, in the time zone of the camera. */
    suspend fun clips(day: String, zone: String, camera: String): Clips {
        val url = base.newBuilder().addQueryParameter("day", day).addQueryParameter("zone", zone).addQueryParameter("camera", camera).build()
        return json.decodeFromString(get("clips?${url.encodedQuery}"))
    }

    suspend fun post(path: String, body: JsonObject): JsonObject = json.decodeFromString(send(request(path).post(json.encodeToString(body).toRequestBody(JSON)).build()).first)

    suspend fun delete(path: String) {
        send(request(path).delete().build())
    }

    /** Gives a file to [use], away from the main thread. */
    suspend fun <T> file(path: String, use: (Response) -> T): T = away {
        try {
            patient.newCall(request(path).build()).execute().use { r ->
                if (!r.isSuccessful) throw Refused(errorIn(r.body.string()) ?: "server")
                use(r)
            }
        } catch (e: Refused) {
            throw e
        } catch (_: IOException) {
            throw Refused("offline")
        }
    }

    suspend fun logout() {
        send(request("logout").post(EMPTY).build())
    }

    private suspend fun send(request: Request): Pair<String, String> = away {
        try {
            http.newCall(request).execute().use { r ->
                val text = r.body.string()
                if (!r.isSuccessful) throw Refused(errorIn(text) ?: "server")
                val token = r.headers("Set-Cookie").firstOrNull { it.startsWith("$COOKIE=") }
                    ?.substringAfter('=')?.substringBefore(';').orEmpty()
                text to token
            }
        } catch (e: Refused) {
            throw e
        } catch (_: IOException) {
            throw Refused("offline")
        }
    }

    /** Works away from the main thread, but always comes back to it, as what follows changes the screen. */
    private suspend fun <T> away(work: () -> T): T = withContext(Dispatchers.Main.immediate) { withContext(Dispatchers.IO) { work() } }

    companion object {
        const val COOKIE = "mirilla_session"
        private val EMPTY = ByteArray(0).toRequestBody()
        private val JSON = "application/json".toMediaType()

        // A redirect could carry the login somewhere else.
        val http: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()

        /** For connections that stay open. Mirilla says something every 20 seconds. */
        val patient: OkHttpClient = http.newBuilder().readTimeout(50, TimeUnit.SECONDS).build()

        fun errorIn(text: String): String? =
            runCatching { json.decodeFromString<JsonObject>(text)["error"]?.jsonPrimitive?.content }.getOrNull()

        /** Finds the Mirilla at an address as people type it, and logs in. */
        suspend fun login(typed: String, name: String, password: String): Server {
            val base = addressesFor(typed).ifEmpty { throw Refused("bad_server") }
                .firstOrNull { url ->
                    val state = runCatching { json.decodeFromString<JsonObject>(Server(url, "").get("state")) }.getOrNull()
                    state != null && "setup" in state
                } ?: throw Refused("no_mirilla")
            val nobody = Server(base, "")
            val body = json.encodeToString(buildJsonObject { put("name", name.trim()); put("password", password) })
            val (_, token) = nobody.send(nobody.request("login").post(body.toRequestBody(JSON)).build())
            if (token.isEmpty()) throw Refused("server")
            return Server(base, token)
        }
    }
}
