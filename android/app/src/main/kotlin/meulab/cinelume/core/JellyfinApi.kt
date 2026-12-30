package meulab.cinelume.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ClientIdentity(val deviceId: String, val deviceName: String, val version: String) {
    fun header(token: String?): String = buildList {
        add("Client" to "Cinelume"); add("Device" to deviceName); add("DeviceId" to deviceId); add("Version" to version)
        if (token != null) add("Token" to token)
    }.joinToString(", ", "MediaBrowser ") { (k, v) -> "$k=\"${URLEncoder.encode(v, "UTF-8").replace("+", "%20")}\"" }
}

sealed class ApiException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class Unauthorized : ApiException("unauthorized")
    class Http(val code: Int) : ApiException("http $code")
    class Unreachable(cause: Throwable) : ApiException("unreachable", cause)
    class BadAnswer(cause: Throwable) : ApiException("bad answer", cause)
}

val CinelumeJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

enum class ImageKind(val path: String) { Primary("Primary"), Backdrop("Backdrop"), Thumb("Thumb"), Logo("Logo") }

/** Calls that need no session: finding a server and signing in. */
class JellyfinAuthApi(private val http: OkHttpClient, private val identity: ClientIdentity) {
    suspend fun publicInfo(server: String): PublicServerInfo =
        http.fetch(request(server, "System/Info/Public").build(), PublicServerInfo.serializer())

    suspend fun signIn(server: String, user: String, password: String): AuthResult =
        http.fetch(
            request(server, "Users/AuthenticateByName")
                .post(jsonBody(buildJsonObject { put("Username", user); put("Pw", password) })).build(),
            AuthResult.serializer(),
        )

    suspend fun quickConnectEnabled(server: String): Boolean =
        http.text(request(server, "QuickConnect/Enabled").build()).trim().equals("true", ignoreCase = true)

    suspend fun quickConnectStart(server: String): QuickConnectState =
        http.fetch(request(server, "QuickConnect/Initiate").post(ByteArray(0).toRequestBody()).build(), QuickConnectState.serializer())

    suspend fun quickConnectPoll(server: String, secret: String): QuickConnectState =
        http.fetch(request(server, "QuickConnect/Connect", "secret" to secret).build(), QuickConnectState.serializer())

    suspend fun quickConnectSignIn(server: String, secret: String): AuthResult =
        http.fetch(
            request(server, "Users/AuthenticateWithQuickConnect")
                .post(jsonBody(buildJsonObject { put("Secret", secret) })).build(),
            AuthResult.serializer(),
        )

    private fun request(server: String, path: String, vararg query: Pair<String, Any?>) =
        Request.Builder().url(serverUrl(server, path, *query)).header("Authorization", identity.header(null))
}

/** The signed-in API. Create one per [Session]; it never outlives it. */
class JellyfinApi(val session: Session, private val http: OkHttpClient, private val identity: ClientIdentity) {
    val authorization: String get() = identity.header(session.token)

    suspend fun libraries(): List<Item> = page("UserViews", "userId" to session.userId).items

    suspend fun resume(limit: Int = 20): List<Item> =
        page("UserItems/Resume", "userId" to session.userId, "limit" to limit, "mediaTypes" to "Video", "fields" to FIELDS).items

    suspend fun nextUp(limit: Int = 20, seriesId: String? = null): List<Item> =
        page("Shows/NextUp", "userId" to session.userId, "limit" to limit, "seriesId" to seriesId, "fields" to FIELDS, "enableResumable" to false).items

    suspend fun latest(parentId: String, limit: Int = 20): List<Item> =
        get("Items/Latest", ListSerializer(Item.serializer()), "userId" to session.userId, "parentId" to parentId, "limit" to limit, "fields" to FIELDS)

    /** General query; pass Jellyfin parameter names in camelCase (parentId, includeItemTypes, sortBy, ...). */
    suspend fun items(vararg query: Pair<String, Any?>): ItemsPage =
        page("Items", "userId" to session.userId, "fields" to FIELDS, *query)

    suspend fun item(id: String): Item = get("Items/$id", Item.serializer(), "userId" to session.userId)

    suspend fun seasons(seriesId: String): List<Item> =
        page("Shows/$seriesId/Seasons", "userId" to session.userId, "fields" to FIELDS).items

    suspend fun episodes(seriesId: String, seasonId: String? = null): List<Item> =
        page("Shows/$seriesId/Episodes", "userId" to session.userId, "seasonId" to seasonId, "fields" to FIELDS).items

    suspend fun similar(id: String, limit: Int = 16): List<Item> =
        page("Items/$id/Similar", "userId" to session.userId, "limit" to limit, "fields" to FIELDS).items

    suspend fun search(term: String, types: String, limit: Int = 24): List<Item> =
        items("searchTerm" to term, "includeItemTypes" to types, "recursive" to true, "limit" to limit).items

    suspend fun genres(parentId: String): List<Item> =
        page("Genres", "userId" to session.userId, "parentId" to parentId, "sortBy" to "SortName").items

    suspend fun albumArtists(parentId: String?, start: Int, limit: Int): ItemsPage =
        page("Artists/AlbumArtists", "userId" to session.userId, "parentId" to parentId, "startIndex" to start, "limit" to limit, "sortBy" to "SortName", "fields" to FIELDS)

    suspend fun playlistItems(id: String): List<Item> =
        page("Playlists/$id/Items", "userId" to session.userId, "fields" to FIELDS).items

    suspend fun setPlayed(id: String, played: Boolean) = send("UserPlayedItems/$id", if (played) "POST" else "DELETE", null, "userId" to session.userId)

    suspend fun setFavorite(id: String, favorite: Boolean) = send("UserFavoriteItems/$id", if (favorite) "POST" else "DELETE", null, "userId" to session.userId)

    suspend fun lyrics(id: String): Lyrics = get("Audio/$id/Lyrics", Lyrics.serializer())

    suspend fun segments(id: String): List<MediaSegment> = get("MediaSegments/$id", MediaSegments.serializer()).items

    /** [body] is the PlaybackInfoDto, including DeviceProfile. */
    suspend fun playbackInfo(id: String, body: JsonObject): PlaybackInfo =
        http.fetch(request("Items/$id/PlaybackInfo", "userId" to session.userId).post(jsonBody(body)).build(), PlaybackInfo.serializer())

    suspend fun reportStart(body: JsonObject) = send("Sessions/Playing", "POST", body)
    suspend fun reportProgress(body: JsonObject) = send("Sessions/Playing/Progress", "POST", body)
    suspend fun reportStopped(body: JsonObject) = send("Sessions/Playing/Stopped", "POST", body)

    suspend fun stopEncoding(playSessionId: String) =
        send("Videos/ActiveEncodings", "DELETE", null, "deviceId" to identity.deviceId, "playSessionId" to playSessionId)

    suspend fun signOut() = send("Sessions/Logout", "POST", null)

    /** Absolute URL without credentials. Send [authorization] as the Authorization header instead. */
    fun url(path: String, vararg query: Pair<String, Any?>): HttpUrl = serverUrl(session.server, path, *query)

    /** Resolves server-relative URLs such as TranscodingUrl and DeliveryUrl, keeping the server's base path. */
    fun resolve(relative: String): String =
        if (relative.startsWith("http://") || relative.startsWith("https://")) relative
        else session.server + "/" + relative.trimStart('/')

    fun image(itemId: String, kind: ImageKind, tag: String?, width: Int): String =
        url("Items/$itemId/Images/${kind.path}", "tag" to tag, "fillWidth" to width, "quality" to 90).toString()

    private suspend fun page(path: String, vararg query: Pair<String, Any?>) = get(path, ItemsPage.serializer(), *query)

    private suspend fun <T> get(path: String, type: DeserializationStrategy<T>, vararg query: Pair<String, Any?>): T =
        http.fetch(request(path, *query).build(), type)

    private suspend fun send(path: String, method: String, body: JsonObject?, vararg query: Pair<String, Any?>) {
        val payload = if (method == "DELETE") null else body?.let(::jsonBody) ?: ByteArray(0).toRequestBody()
        http.text(request(path, *query).method(method, payload).build())
    }

    private fun request(path: String, vararg query: Pair<String, Any?>) =
        Request.Builder().url(url(path, *query)).header("Authorization", authorization)

    companion object {
        const val FIELDS = "Overview,PrimaryImageAspectRatio,ChildCount,Genres"
    }
}

fun serverUrl(server: String, path: String, vararg query: Pair<String, Any?>): HttpUrl {
    val base = "$server/$path".toHttpUrlOrNull() ?: throw ApiException.BadAnswer(IllegalArgumentException("bad url"))
    return base.newBuilder().apply {
        query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) }
    }.build()
}

private fun jsonBody(body: JsonElement) = body.toString().toRequestBody("application/json".toMediaType())

private suspend fun <T> OkHttpClient.fetch(request: Request, type: DeserializationStrategy<T>): T {
    val text = text(request)
    return try {
        withContext(Dispatchers.Default) { CinelumeJson.decodeFromString(type, text) }
    } catch (e: IllegalArgumentException) {
        throw ApiException.BadAnswer(e)
    }
}

private suspend fun OkHttpClient.text(request: Request): String {
    val response = suspendCancellableCoroutine<Response> { cont ->
        val call = newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(ApiException.Unreachable(e)) }
            override fun onResponse(call: Call, response: Response) { if (cont.isActive) cont.resume(response) else response.close() }
        })
    }
    return withContext(Dispatchers.IO) {
        response.use {
            if (it.code == 401) throw ApiException.Unauthorized()
            if (!it.isSuccessful) throw ApiException.Http(it.code)
            try { it.body.string() } catch (e: IOException) { throw ApiException.Unreachable(e) }
        }
    }
}
