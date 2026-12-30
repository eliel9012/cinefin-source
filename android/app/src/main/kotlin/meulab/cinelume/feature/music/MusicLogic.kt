package meulab.cinelume.feature.music

import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.Lyrics
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.TICKS_PER_MS
import kotlin.random.Random

/* Pure decisions of the music feature, kept apart from Android so they can be tested. */

/** What the player opens for one song. [mimeType] is set only when the player cannot guess it. */
data class SongStream(val url: String, val transcoded: Boolean, val mimeType: String? = null)

private const val HLS_MIME = "application/x-mpegURL"

private val directContainers = setOf("mp3", "aac", "adts", "m4a", "m4b", "mp4", "mov", "flac", "ogg", "oga", "opus", "wav", "webm", "webma", "mka", "matroska")
private val directCodecs = setOf("mp3", "aac", "flac", "opus", "vorbis")

/** True when Media3 plays the original file. Unknown facts count as playable; the player falls back on failure. */
fun playsDirectly(source: MediaSource?): Boolean {
    if (source == null) return true
    val containers = source.container?.lowercase()?.split(',').orEmpty()
    if (containers.isNotEmpty() && containers.none { it in directContainers }) return false
    val codec = source.streams.firstOrNull { it.type == "Audio" }?.codec?.lowercase() ?: return true
    return codec in directCodecs || codec.startsWith("pcm_")
}

/**
 * The original file when it can be played, otherwise the server's HLS/AAC transcode, which stays
 * seekable. No credential goes into the URL; the data source adds the Authorization header.
 */
fun songStream(api: JellyfinApi, item: Item, deviceId: String, forceTranscode: Boolean = false): SongStream {
    if (!forceTranscode && playsDirectly(item.mediaSources.firstOrNull())) {
        return SongStream(api.url("Audio/${item.id}/stream", "static" to true).toString(), transcoded = false)
    }
    val url = api.url(
        "Audio/${item.id}/universal",
        "userId" to api.session.userId,
        "deviceId" to deviceId,
        // Only mp3 is offered as direct, so anything that reaches here is converted.
        "container" to if (item.mediaSources.firstOrNull()?.container?.lowercase() == "mp3") "wav" else "mp3",
        "transcodingContainer" to "ts",
        "transcodingProtocol" to "hls",
        "audioCodec" to "aac",
        "maxStreamingBitrate" to 320_000,
    )
    return SongStream(url.toString(), transcoded = true, mimeType = HLS_MIME)
}

/** A new play order that starts with the song at [first]. */
fun <T> shuffledFrom(queue: List<T>, first: Int, random: Random = Random): List<T> =
    if (first !in queue.indices) queue.shuffled(random)
    else listOf(queue[first]) + queue.filterIndexed { i, _ -> i != first }.shuffled(random)

/**
 * Puts a shuffled queue back into the [original] order. Returns the songs that belong before and
 * after the current one. Removed songs stay removed; songs added meanwhile go to the end.
 */
fun unshuffled(queue: List<String>, current: Int, original: List<String>): Pair<List<String>, List<String>> {
    val now = queue.getOrNull(current) ?: return emptyList<String>() to emptyList()
    val left = queue.filterIndexed { i, _ -> i != current }.toMutableList()
    val before = mutableListOf<String>()
    val after = mutableListOf<String>()
    var passed = false
    for (id in original) {
        if (!passed && id == now) passed = true
        else if (left.remove(id)) (if (passed) after else before).add(id)
    }
    after += left
    return before to after
}

/** Counts songs that failed one after another, so a dead server does not race through the queue. */
class FailureBudget(private val limit: Int = 3) {
    private var failures = 0

    /** Returns true when it is still worth trying the next song. */
    fun failed(): Boolean = ++failures < limit
    fun succeeded() { failures = 0 }
}

enum class ReportKind { Start, Progress, Stopped }

/** Turns "what is playing now" snapshots into the server's start / progress / stopped calls. */
class ReportTracker<T : Any>(private val send: (ReportKind, T, positionMs: Long, paused: Boolean) -> Unit) {
    private var song: T? = null
    private var position = 0L

    /** [song] null means nothing is playing any more. */
    fun update(song: T?, positionMs: Long, paused: Boolean) {
        if (song != this.song) {
            // Nothing follows: the position given is where the old song ended.
            if (song == null && positionMs > 0) position = positionMs
            stop()
            this.song = song
            position = positionMs
            if (song != null) send(ReportKind.Start, song, positionMs, paused)
        } else if (song == null) {
            return
        } else {
            position = positionMs
            send(ReportKind.Progress, song, positionMs, paused)
        }
    }

    /** The current song ended at [positionMs]; call before the player moves on. */
    fun finished(positionMs: Long) {
        position = positionMs
        stop()
    }

    private fun stop() {
        song?.let { send(ReportKind.Stopped, it, position, false) }
        song = null
    }
}

data class LyricsText(val lines: List<String>, /** Empty when the words are not timed. */ val startsMs: List<Long>) {
    val synced get() = startsMs.isNotEmpty()

    /** The line being sung at [positionMs], or -1 before the first one. */
    fun lineAt(positionMs: Long): Int = startsMs.indexOfLast { it <= positionMs }
}

/** Null when there are no words. Identical stamps on every line are not synchronization. */
fun lyricsText(lyrics: Lyrics): LyricsText? {
    val lines = lyrics.lines.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }
    if (lines.isEmpty()) return null
    val timed = lines.all { it.startTicks != null } && lines.mapNotNull { it.startTicks }.toSet().size > 1
    val ordered = if (timed) lines.sortedBy { it.startTicks } else lines
    return LyricsText(ordered.map { it.text.trim() }, if (timed) ordered.map { it.startTicks!! / TICKS_PER_MS } else emptyList())
}

/** 3:07, or 1:02:03 for long ones. */
fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val tail = "%02d".format(s % 60)
    return if (s < 3600) "${s / 60}:$tail" else "${s / 3600}:%02d:$tail".format(s / 60 % 60)
}

/** Tracks grouped by disc, in the order received. Disc numbers only matter when there is more than one. */
fun discs(tracks: List<Item>): List<Pair<Int?, List<Item>>> {
    val groups = tracks.groupBy { it.parentIndex ?: 1 }.toSortedMap()
    return if (groups.size < 2) listOf(null to tracks) else groups.map { it.key to it.value }
}
