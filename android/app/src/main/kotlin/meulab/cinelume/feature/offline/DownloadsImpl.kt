package meulab.cinelume.feature.offline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Downloads
import meulab.cinelume.core.Item
import meulab.cinelume.core.Session
import meulab.cinelume.core.SessionState
import meulab.cinelume.core.TICKS_PER_MS
import java.io.File
import java.util.concurrent.TimeUnit

fun createDownloads(app: AppContainer): Downloads = DownloadsImpl(app)

/** The .srt files saved beside a download; names end in ".<stream index>.<language>.srt". */
fun Downloads.offlineSubtitles(itemId: String): List<File> = (this as? DownloadsImpl)?.subtitles(itemId).orEmpty()

private const val TAG = "offline"
private const val PARALLEL = 2

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsImpl(private val app: AppContainer) : Downloads {
    private val context = app.context
    private val work by lazy { WorkManager.getInstance(context) }
    private val stores = HashMap<String, OfflineStore>()
    private val scheduling = Mutex()
    private val prefs = context.getSharedPreferences("offline", Context.MODE_PRIVATE)

    val records: StateFlow<List<Record>> = app.state
        .flatMapLatest { (it as? SessionState.SignedIn)?.let { s -> store(s.api.session).records } ?: flowOf(emptyList()) }
        .stateIn(app.scope, SharingStarted.Eagerly, current()?.records?.value.orEmpty())

    override val entries: StateFlow<List<DownloadEntry>> = records
        .map { list -> list.map { it.entry } }
        .stateIn(app.scope, SharingStarted.Eagerly, records.value.map { it.entry })

    init {
        app.scope.launch {
            var signedOut = false
            app.state.collect { state ->
                if (state is SessionState.SignedOut) signedOut = true
                if (state is SessionState.SignedIn) {
                    // After signing in again, do not sit out an old retry delay.
                    schedule(replace = signedOut)
                    signedOut = false
                    if (current()?.records?.value?.any { it.entry.positionPending } == true) syncPositions()
                }
            }
        }
        app.scope.launch {
            app.settings.flow.map { it.downloadOnlyOnWifi }.distinctUntilChanged().collect { wifiOnly ->
                val changed = prefs.getBoolean("wifi", wifiOnly) != wifiOnly
                prefs.edit().putBoolean("wifi", wifiOnly).apply()
                if (changed) schedule(replace = true)
            }
        }
    }

    // region Where things live

    private val indexDir get() = File(context.filesDir, "offline")
    private val dataRoots get() = listOfNotNull(context.getExternalFilesDir(null), context.noBackupFilesDir).map { File(it, "offline") }

    fun owner(session: Session) = ownerKey(session.server, session.userId)

    @Synchronized
    fun store(session: Session): OfflineStore = owner(session).let { key ->
        stores.getOrPut(key) {
            OfflineStore(File(indexDir, "$key.json")).also { store ->
                // A fresh process has no transfer running yet.
                store.edit { list ->
                    list.map { if (it.entry.status == DownloadStatus.Running) it.status(DownloadStatus.Queued) else it }
                }
            }
        }
    }

    private fun current(): OfflineStore? = app.api?.let { store(it.session) }

    fun folder(session: Session): File = File(dataRoots.first(), owner(session))

    private fun folder(): File? = app.api?.let { folder(it.session) }

    fun artworkFile(folder: File, itemId: String) = File(folder, "${safeName(itemId)}.jpg")

    fun partFile(folder: File, itemId: String, transcoded: Boolean) =
        File(folder, safeName(itemId) + if (transcoded) ".encode.part" else ".part")

    // endregion
    // region Downloads

    override fun enqueue(item: Item) {
        val store = current() ?: return
        store.edit { list ->
            val old = list.firstOrNull { it.id == item.id }
            when {
                old == null -> list + Record(DownloadEntry(item, DownloadStatus.Queued), serverTicks = item.userData.positionTicks)
                old.entry.status == DownloadStatus.Failed -> list - old + old.status(DownloadStatus.Queued)
                else -> list
            }
        }
        askForNotifications(context)
        app.scope.launch { schedule() }
    }

    override fun cancel(itemId: String) {
        if (current()?.get(itemId)?.entry?.status != DownloadStatus.Done) delete(itemId)
    }

    override fun delete(itemId: String) {
        val session = app.api?.session ?: return
        val store = store(session)
        work.cancelUniqueWork(workName(owner(session), itemId))
        val folder = folder(session)
        store.edit { list ->
            list.firstOrNull { it.id == itemId }?.let { removeFiles(folder, it) }
            list.filterNot { it.id == itemId }
        }
        app.scope.launch { schedule() }
    }

    override fun retry(itemId: String) {
        val session = app.api?.session ?: return
        val store = store(session)
        store.edit { list ->
            val old = list.firstOrNull { it.id == itemId } ?: return@edit list
            // To the end of the queue, so no more than two ever run.
            list - old + old.status(DownloadStatus.Queued)
        }
        app.scope.launch { schedule(replaceId = itemId) }
    }

    override fun localFile(itemId: String): File? {
        val record = current()?.get(itemId) ?: return null
        if (record.entry.status != DownloadStatus.Done) return null
        val name = record.entry.fileName ?: return null
        return folder()?.let { File(it, name) }?.takeIf { it.isFile }
    }

    override fun localArtwork(itemId: String): File? = folder()?.let { artworkFile(it, itemId) }?.takeIf { it.isFile }

    fun subtitles(itemId: String): List<File> {
        val prefix = safeName(itemId) + "."
        return folder()?.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".srt") }?.sortedBy { it.name }.orEmpty()
    }

    override fun savePosition(itemId: String, positionMs: Long, sentToServer: Boolean) {
        val store = current() ?: return
        if (store[itemId] == null) return
        val ticks = positionMs * TICKS_PER_MS
        store.update(itemId) {
            it.copy(
                entry = it.entry.copy(
                    item = it.entry.item.copy(userData = it.entry.item.userData.copy(positionTicks = ticks)),
                    localPositionMs = positionMs,
                    positionPending = !sentToServer,
                ),
                serverTicks = if (sentToServer) ticks else it.serverTicks,
                positionAt = System.currentTimeMillis(),
            )
        }
        if (!sentToServer) syncPositions()
    }

    override suspend fun clear() {
        work.cancelAllWorkByTag(TAG).await()
        synchronized(this) {
            stores.values.forEach { it.close() }
            stores.clear()
        }
        withContext(Dispatchers.IO) {
            dataRoots.forEach { it.deleteRecursively() }
            indexDir.deleteRecursively()
        }
    }

    /** Bytes used by the signed-in account and bytes still free where downloads go. */
    suspend fun storage(): Pair<Long, Long> = withContext(Dispatchers.IO) {
        val folder = folder() ?: return@withContext 0L to 0L
        folder.mkdirs()
        folder.walkBottomUp().filter { it.isFile }.sumOf { it.length() } to folder.usableSpace
    }

    private fun removeFiles(folder: File, record: Record) {
        record.entry.fileName?.let { File(folder, it).delete() }
        partFile(folder, record.id, false).delete()
        partFile(folder, record.id, true).delete()
        artworkFile(folder, record.id).delete()
        val prefix = safeName(record.id) + "."
        folder.listFiles { f -> f.name.startsWith(prefix) && f.name.endsWith(".srt") }?.forEach { it.delete() }
    }

    // endregion
    // region Scheduling

    private fun workName(owner: String, itemId: String) = "offline-$owner-${safeName(itemId)}"

    /** Hands the first [PARALLEL] unfinished downloads to WorkManager; the rest wait in the list. */
    suspend fun schedule(replace: Boolean = false, replaceId: String? = null) = scheduling.withLock {
        val session = app.api?.session ?: return@withLock
        val owner = owner(session)
        val wifiOnly = app.settings.flow.first().downloadOnlyOnWifi
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        store(session).records.value.filter { it.active }.take(PARALLEL).forEach { record ->
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInputData(workDataOf(DownloadWorker.ITEM to record.id, DownloadWorker.OWNER to owner))
                .addTag(TAG)
                .build()
            val policy = if (replace || record.id == replaceId) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            work.enqueueUniqueWork(workName(owner, record.id), policy, request)
        }
    }

    private fun syncPositions() {
        val request = OneTimeWorkRequestBuilder<PositionSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        work.enqueueUniqueWork("offline-positions", ExistingWorkPolicy.REPLACE, request)
    }

    // endregion
}

fun Record.status(status: DownloadStatus, reason: FailReason? = null) =
    copy(entry = entry.copy(status = status), reason = reason)
