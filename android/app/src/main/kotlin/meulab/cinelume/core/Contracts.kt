package meulab.cinelume.core

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.io.File

enum class DownloadStatus { Queued, Running, Done, Failed }

@Serializable
data class DownloadEntry(
    val item: Item,
    val status: DownloadStatus,
    val bytes: Long = 0,
    val totalBytes: Long? = null,
    /** Name inside the downloads folder. */
    val fileName: String? = null,
    /** Playback position kept on the device while offline, sent to the server later. */
    val localPositionMs: Long = 0,
    val positionPending: Boolean = false,
)

/** Implemented in feature/offline. Survives process death; the list belongs to the signed-in user. */
interface Downloads {
    val entries: StateFlow<List<DownloadEntry>>
    fun enqueue(item: Item)
    fun cancel(itemId: String)
    fun delete(itemId: String)
    fun retry(itemId: String)
    /** The finished file, or null when there is none. */
    fun localFile(itemId: String): File?
    /** Local artwork saved with the download, or null. */
    fun localArtwork(itemId: String): File?
    fun savePosition(itemId: String, positionMs: Long, sentToServer: Boolean)
    /** Sign-out: removes every file and entry. */
    suspend fun clear()
}

data class MusicState(
    val queue: List<Item> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val failed: Boolean = false,
) {
    val current: Item? get() = queue.getOrNull(index)
}

enum class RepeatMode { Off, All, One }

/** Implemented in feature/music on top of a MediaSessionService. */
interface MusicPlayer {
    val state: StateFlow<MusicState>
    fun play(queue: List<Item>, index: Int, shuffle: Boolean = false)
    fun toggle()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun skipToIndex(index: Int)
    fun addToQueue(items: List<Item>)
    fun removeFromQueue(index: Int)
    fun setShuffle(on: Boolean)
    fun setRepeat(mode: RepeatMode)
    /** Stops and empties the queue (sign-out, video starting). */
    fun stop()
}
