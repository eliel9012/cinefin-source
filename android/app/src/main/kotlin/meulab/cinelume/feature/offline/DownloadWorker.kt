package meulab.cinelume.feature.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import meulab.cinelume.CinelumeApp
import meulab.cinelume.R
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.SessionState
import meulab.cinelume.ui.components.posterUrl
import meulab.cinelume.ui.components.wideUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

private val CONTAINERS = setOf("Series", "Season", "MusicAlbum", "Playlist")
private const val CHANNEL = "downloads"
private const val MAX_ATTEMPTS = 8

private suspend fun AppContainer.readyState() = state.first { it !is SessionState.Loading }

/** Saves one item (or lists the items of a series, season or album). The session is read at run time. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = (context.applicationContext as CinelumeApp).container
    private val id = inputData.getString(ITEM).orEmpty()

    private var inForeground = false

    override suspend fun doWork(): Result {
        // Signed out: wait rather than fail.
        val api = (app.readyState() as? SessionState.SignedIn)?.api ?: return Result.retry()
        val downloads = app.downloads as DownloadsImpl
        if (downloads.owner(api.session) != inputData.getString(OWNER)) return Result.success()
        val store = downloads.store(api.session)
        val record = store[id] ?: return Result.success()
        if (!record.active) return Result.success()

        val before = record.entry.bytes
        store.update(id) { it.status(DownloadStatus.Running) }
        foreground(record.entry.item, record.entry.bytes, record.entry.totalBytes)
        var reason: FailReason? = null
        try {
            if (record.entry.item.type in CONTAINERS) expand(api, store, record)
            else save(api, downloads, store)
        } catch (e: CancellationException) {
            store.update(id) { if (it.entry.status == DownloadStatus.Running) it.status(DownloadStatus.Queued) else it }
            throw e
        } catch (e: ApiException.Unauthorized) {
            store.update(id) { it.status(DownloadStatus.Queued) }
            app.sessionExpired(api)
            return Result.retry()
        } catch (e: NoSpaceException) {
            reason = FailReason.NoSpace
        } catch (e: ApiException.Http) {
            reason = when {
                e.code == 403 -> FailReason.NotAllowed
                e.code == 404 -> FailReason.NotFound
                e.code >= 500 && runAttemptCount < MAX_ATTEMPTS -> return later(store)
                else -> FailReason.Server
            }
        } catch (e: IOException) {
            // A transfer that keeps advancing is never given up on.
            val advanced = (store[id]?.entry?.bytes ?: 0) > before
            if (advanced || runAttemptCount < MAX_ATTEMPTS) return later(store)
            reason = FailReason.Network
        } catch (e: Exception) {
            reason = FailReason.Unknown
        }
        reason?.let { r -> store.update(id) { it.status(DownloadStatus.Failed, r) } }
        downloads.schedule()
        return Result.success()
    }

    private fun later(store: OfflineStore): Result {
        store.update(id) { it.status(DownloadStatus.Queued) }
        return Result.retry()
    }

    /** Replaces a series, season, album or playlist placeholder with what it holds. */
    private suspend fun expand(api: JellyfinApi, store: OfflineStore, placeholder: Record) {
        val item = placeholder.entry.item
        val children = when (item.type) {
            "Series" -> api.episodes(item.id)
            "Season" -> api.episodes(item.seriesId ?: api.item(item.id).seriesId ?: throw ApiException.Http(404), item.id)
            "Playlist" -> api.playlistItems(item.id)
            else -> api.items("parentId" to item.id, "includeItemTypes" to "Audio", "recursive" to true,
                "sortBy" to "ParentIndexNumber,IndexNumber,SortName").items
        }.distinctBy { it.id }
        if (children.isEmpty()) throw ApiException.Http(404)
        store.edit { list ->
            val at = list.indexOfFirst { it.id == item.id }
            if (at < 0) return@edit list
            val known = list.associateBy { it.id }
            val added = children.filter { known[it.id] == null || known[it.id]?.entry?.status == DownloadStatus.Failed }
                .map { Record(DownloadEntry(it, DownloadStatus.Queued), serverTicks = it.userData.positionTicks) }
            val gone = added.map { it.id }.toSet() + item.id
            val head = list.take(at).filterNot { it.id in gone }
            head + added + list.drop(at).filterNot { it.id in gone }
        }
    }

    private suspend fun save(api: JellyfinApi, downloads: DownloadsImpl, store: OfflineStore) {
        val item = api.item(id)
        val source = item.mediaSources.firstOrNull()
        val audio = isAudio(item)
        val bitrate = app.settings.flow.first().downloadBitrate
        val transcode = bitrate > 0 && !audio
        val folder = downloads.folder(api.session)
        // A transcode has its own partial file, so it is never resumed as if it were the original.
        val part = downloads.partFile(folder, id, transcode)
        val record = store[id] ?: return
        // What the person watched offline and has not been sent yet survives the refresh.
        store.update(id) {
            val kept = if (it.entry.positionPending) item.copy(userData = it.entry.item.userData) else item
            it.copy(
                entry = it.entry.copy(item = kept, totalBytes = if (transcode) null else source?.size),
                serverTicks = if (it.entry.positionPending) it.serverTicks else item.userData.positionTicks,
            )
        }
        val transfer = Transfer(app.http.newBuilder().readTimeout(2, TimeUnit.MINUTES).build(), api.authorization)
        var shownAt = 0L
        var savedAt = 0L
        val progress: (Transfer.Progress) -> Unit = { p ->
            val now = System.currentTimeMillis()
            if (now - shownAt >= 700) {
                shownAt = now
                val persist = now - savedAt >= 3_000
                if (persist) savedAt = now
                store.update(id, persist) { it.copy(entry = it.entry.copy(bytes = p.bytes, totalBytes = p.total)) }
                notify(item, p.bytes, p.total)
            }
        }
        val remember: (String?) -> Unit = { v -> store.update(id) { it.copy(validator = v) } }

        val extension: String
        if (transcode) {
            extension = "mp4"
            val session = UUID.randomUUID().toString().replace("-", "")
            val url = api.url("Videos/$id/stream.mp4", *transcodeQuery(bitrate, source?.id, app.identity().deviceId, session))
            var finished = false
            try {
                transfer.fetch(url, part, null, null, resumable = false,
                    estimate = estimatedBytes(bitrate, item.runtimeMs), onProgress = progress)
                finished = true
            } finally {
                if (!finished) app.scope.launchQuietly { api.stopEncoding(session) }
            }
        } else {
            extension = fileExtension(source?.container, audio)
            val direct = api.url("Items/$id/Download")
            val stream = api.url(if (audio) "Audio/$id/stream" else "Videos/$id/stream",
                "static" to true, "mediaSourceId" to source?.id, "deviceId" to app.identity().deviceId)
            suspend fun original(useStream: Boolean, validator: String?) = transfer.fetch(
                if (useStream) stream else direct, part, validator, source?.size, resumable = true,
                onValidator = remember, onProgress = progress,
            )
            try {
                original(record.useStream, record.validator)
            } catch (e: ApiException.Http) {
                if (e.code != 403 || record.useStream) throw e
                store.update(id) { it.copy(useStream = true, validator = null) }
                part.delete()
                original(true, null)
            }
        }

        saveArtwork(api, downloads, folder, item)
        sidecarSubtitles(source?.streams.orEmpty(), transcode).forEach { stream ->
            val url = api.url("Videos/$id/${source?.id ?: id}/Subtitles/${stream.index}/0/Stream.srt")
            try {
                transfer.fetch(url, File(folder, subtitleFileName(id, stream)), null, null, resumable = false)
            } catch (e: IOException) {
                // A missing subtitle must not throw away a finished film.
                File(folder, subtitleFileName(id, stream)).delete()
                if (e is ApiException.Unauthorized || e is NoSpaceException) throw e
            }
        }

        val name = "${safeName(id)}.$extension"
        val kept = store.ifPresent(id) {
            val done = File(folder, name)
            if (!part.renameTo(done)) throw IOException("rename failed")
            store.update(id) { r ->
                r.copy(entry = r.entry.copy(status = DownloadStatus.Done, bytes = done.length(), totalBytes = done.length(), fileName = name), reason = null, validator = null)
            }
        }
        if (!kept) part.delete()
    }

    private suspend fun saveArtwork(api: JellyfinApi, downloads: DownloadsImpl, folder: File, item: Item) {
        val url = posterUrl(api, item, 480) ?: wideUrl(api, item, 480)
            ?: item.albumId?.let { api.image(it, ImageKind.Primary, item.albumPrimaryTag, 480) } ?: return
        val target = downloads.artworkFile(folder, id)
        try {
            Transfer(app.http, api.authorization).fetch(url.toHttpUrl(), target, null, null, resumable = false)
        } catch (e: IOException) {
            target.delete()
            if (e is ApiException.Unauthorized) throw e
        }
    }

    private suspend fun foreground(item: Item, bytes: Long, total: Long?) {
        try {
            val notificationId = id.hashCode()
            val notification = notification(item, bytes, total)
            setForeground(
                if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else ForegroundInfo(notificationId, notification),
            )
            inForeground = true
        } catch (e: IllegalStateException) {
            // Started in the background, or today's data-sync allowance is used up (Android 15):
            // carry on without it; the system may stop the work, and it resumes from the partial file.
        }
    }

    private fun notify(item: Item, bytes: Long, total: Long?) {
        // Outside the foreground service nothing would remove an ongoing notification.
        if (isStopped || !inForeground) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        // Without the permission this is silently dropped.
        manager.notify(id.hashCode(), notification(item, bytes, total))
    }

    private fun notification(item: Item, bytes: Long, total: Long?) = run {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.offline_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val cancel = PendingIntent.getBroadcast(
            context, id.hashCode(),
            Intent(context, CancelDownloadReceiver::class.java).setData(Uri.fromParts("download", id, null)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE) }
        NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.offline_notification_title))
            .setContentText(item.name)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setProgress(100, if (total != null && total > 0) (bytes * 100 / total).toInt() else 0, total == null)
            .addAction(0, context.getString(R.string.common_cancel), cancel)
            .build()
    }

    companion object {
        const val ITEM = "item"
        const val OWNER = "owner"
    }
}

private fun CoroutineScope.launchQuietly(block: suspend () -> Unit) {
    launch {
        try { block() } catch (e: IOException) { /* The server ends idle encodes by itself. */ }
    }
}
