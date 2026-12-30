package meulab.cinelume.feature.offline

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import meulab.cinelume.CinelumeApp
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.CinelumeJson
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.SessionState
import meulab.cinelume.core.TICKS_PER_MS
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant

/** Sends the positions watched without a connection, once the server can be reached. */
class PositionSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = (context.applicationContext as CinelumeApp).container

    override suspend fun doWork(): Result {
        val api = (app.state.first { it !is SessionState.Loading } as? SessionState.SignedIn)?.api ?: return Result.retry()
        val store = (app.downloads as DownloadsImpl).store(api.session)
        return try {
            if (sendPendingPositions(api, app.http, store)) app.libraryChanged()
            Result.success()
        } catch (e: ApiException.Unauthorized) {
            app.sessionExpired(api)
            Result.retry()
        } catch (e: IOException) {
            Result.retry()
        }
    }
}

/** Returns true when at least one position reached the server. */
suspend fun sendPendingPositions(api: JellyfinApi, http: OkHttpClient, store: OfflineStore): Boolean {
    var sent = false
    for (record in store.records.value.filter { it.entry.positionPending }) {
        val (server, playedAt) = try {
            serverState(api, http, record.id)
        } catch (e: ApiException.Http) {
            if (e.code != 404) throw e
            // Gone from the server: nothing to tell it.
            store.update(record.id) { it.copy(entry = it.entry.copy(positionPending = false)) }
            continue
        }
        val ticks = record.entry.localPositionMs * TICKS_PER_MS
        val send = shouldSendPosition(record.serverTicks, server.userData.positionTicks, playedAt, record.positionAt)
        if (send) {
            api.reportStopped(buildJsonObject {
                put("ItemId", record.id)
                put("PositionTicks", ticks)
            })
            sent = true
        }
        store.update(record.id) {
            // Watched again in the meantime: leave it pending for the next run.
            if (it.positionAt != record.positionAt) return@update it
            val now = if (send) ticks else server.userData.positionTicks
            it.copy(
                entry = it.entry.copy(
                    item = it.entry.item.copy(userData = it.entry.item.userData.copy(positionTicks = now)),
                    localPositionMs = now / TICKS_PER_MS,
                    positionPending = false,
                ),
                serverTicks = now,
            )
        }
    }
    return sent
}

/** The item as the server has it now, and when it was last played (UserData.LastPlayedDate). */
private suspend fun serverState(api: JellyfinApi, http: OkHttpClient, id: String): Pair<Item, Long?> = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(api.url("Items/$id", "userId" to api.session.userId))
        .header("Authorization", api.authorization).build()
    http.newCall(request).execute().use {
        if (it.code == 401) throw ApiException.Unauthorized()
        if (!it.isSuccessful) throw ApiException.Http(it.code)
        try {
            val json = CinelumeJson.parseToJsonElement(it.body.string()).jsonObject
            val played = (json["UserData"] as? JsonObject)?.get("LastPlayedDate")?.jsonPrimitive?.content
            CinelumeJson.decodeFromJsonElement(Item.serializer(), json) to
                played?.let { date -> runCatching { Instant.parse(date).toEpochMilli() }.getOrNull() }
        } catch (e: IllegalArgumentException) {
            throw ApiException.BadAnswer(e)
        }
    }
}
