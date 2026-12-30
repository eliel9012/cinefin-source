package meulab.cinelume.feature.offline

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import meulab.cinelume.core.CinelumeJson
import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

@Serializable
enum class FailReason { NoSpace, NotAllowed, NotFound, Server, Network, Unknown }

/** What the index keeps for one download; [entry] is the part the rest of the app sees. */
@Serializable
data class Record(
    val entry: DownloadEntry,
    val reason: FailReason? = null,
    /** ETag or Last-Modified of the partial file, for If-Range. */
    val validator: String? = null,
    /** The server refused Items/{id}/Download, so the static stream is used. */
    val useStream: Boolean = false,
    /** Server position the last time the server and this device agreed. */
    val serverTicks: Long = 0,
    /** When the pending position was watched (epoch milliseconds). */
    val positionAt: Long = 0,
) {
    val id get() = entry.item.id
    val active get() = entry.status == DownloadStatus.Queued || entry.status == DownloadStatus.Running
}

@Serializable
private data class Index(val version: Int = 1, val records: List<Record> = emptyList())

/** Which account a list belongs to. Server and user together, so another account never sees it. */
fun ownerKey(server: String, userId: String): String = sha256("$server\n$userId").take(32)

/** A file name made from a server id, never from a title. */
fun safeName(id: String): String =
    if (id.isNotEmpty() && id.length <= 80 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }) id
    else sha256(id).take(32)

private fun sha256(text: String) =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** One account's list, mirrored to [file] as JSON. Every method is safe to call from any thread. */
class OfflineStore(private val file: File) {
    private val state = MutableStateFlow(load())
    val records: StateFlow<List<Record>> = state
    private var closed = false

    operator fun get(id: String): Record? = state.value.firstOrNull { it.id == id }

    /** Applies [change] to the list; [persist] false keeps frequent progress ticks off the disk. */
    @Synchronized
    fun edit(persist: Boolean = true, change: (List<Record>) -> List<Record>) {
        if (closed) return
        state.value = change(state.value)
        if (persist) write()
    }

    fun update(id: String, persist: Boolean = true, change: (Record) -> Record) =
        edit(persist) { list -> list.map { if (it.id == id) change(it) else it } }

    /** Runs [block] only while [id] is still listed, so a removed download is never brought back. */
    @Synchronized
    fun ifPresent(id: String, block: (Record) -> Unit): Boolean {
        val record = get(id) ?: return false
        if (closed) return false
        block(record)
        return true
    }

    /** Nothing is written after this; used when the account's data is being erased. */
    @Synchronized
    fun close() {
        closed = true
        state.value = emptyList()
    }

    private fun write() {
        val temp = File(file.parentFile, file.name + ".tmp")
        runCatching {
            file.parentFile?.mkdirs()
            FileOutputStream(temp).use {
                it.write(CinelumeJson.encodeToString(Index.serializer(), Index(records = state.value)).toByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun load(): List<Record> {
        if (!file.isFile) return emptyList()
        val text = runCatching { file.readText() }.getOrNull()
        val whole = text?.let { runCatching { CinelumeJson.decodeFromString(Index.serializer(), it).records }.getOrNull() }
        if (whole != null) return whole
        // Damaged: keep a copy for later, then use whatever still reads.
        runCatching { file.copyTo(File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}")) }
        return text?.let(::salvage).orEmpty()
    }

    private fun salvage(text: String): List<Record> {
        val parsed = runCatching { CinelumeJson.parseToJsonElement(text) }.getOrNull()
        val candidates: List<JsonElement> = ((parsed as? JsonObject)?.get("records") as? JsonArray)
            ?: completeObjects(text).mapNotNull { runCatching { CinelumeJson.parseToJsonElement(it) }.getOrNull() }
        return candidates.mapNotNull { runCatching { CinelumeJson.decodeFromJsonElement(Record.serializer(), it) }.getOrNull() }
            .distinctBy { it.id }
    }

    /** The closed objects inside the records array of a truncated file. */
    private fun completeObjects(text: String): List<String> {
        val start = text.indexOf('[', text.indexOf("\"records\"").takeIf { it >= 0 } ?: return emptyList())
        if (start < 0) return emptyList()
        val found = mutableListOf<String>()
        var depth = 0
        var from = 0
        var quoted = false
        var escaped = false
        for (i in start + 1 until text.length) {
            val c = text[i]
            when {
                escaped -> escaped = false
                quoted -> if (c == '\\') escaped = true else if (c == '"') quoted = false
                c == '"' -> quoted = true
                c == '{' -> { if (depth == 0) from = i; depth++ }
                c == '}' -> { depth--; if (depth == 0) found += text.substring(from, i + 1) }
            }
        }
        return found
    }
}
