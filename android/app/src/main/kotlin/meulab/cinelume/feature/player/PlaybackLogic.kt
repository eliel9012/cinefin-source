package meulab.cinelume.feature.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaSegment
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.Settings
import meulab.cinelume.core.TICKS_PER_MS
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale

enum class PlayMethod { DirectPlay, DirectStream, Transcode }

/** "Original" asks the server for no limit. */
const val UNLIMITED_BITRATE = 1_000_000_000

/** Choices offered in the quality list; 0 is the original quality. */
val QUALITY_STEPS = listOf(0, 40_000_000, 20_000_000, 12_000_000, 8_000_000, 4_000_000, 2_000_000, 720_000)

val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** [override] is what the person picked in the player; null follows the network setting. */
fun maxBitrate(settings: Settings, metered: Boolean, override: Int?): Int {
    val chosen = override ?: if (metered) settings.maxBitrateMobile else settings.maxBitrateWifi
    return if (chosen <= 0) UNLIMITED_BITRATE else chosen
}

private val BIBLIOGRAPHIC = mapOf(
    "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl",
    "fre" to "fr", "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "may" to "ms",
    "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
)

private val ISO3: Map<String, String> by lazy {
    Locale.getISOLanguages().associateBy { code -> runCatching { Locale.forLanguageTag(code).isO3Language }.getOrDefault(code) }
}

fun languageKey(code: String?): String {
    val raw = code?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_') ?: return ""
    return if (raw.length == 3) BIBLIOGRAPHIC[raw] ?: ISO3[raw] ?: raw else raw
}

fun sameLanguage(a: String?, b: String?): Boolean = languageKey(a).let { it.isNotEmpty() && it == languageKey(b) }

/** [subtitle] is -1 for off. [audio] is null to leave the choice to the server. */
data class TrackChoice(val audio: Int?, val subtitle: Int)

fun chooseTracks(source: MediaSource?, settings: Settings): TrackChoice {
    val streams = source?.streams.orEmpty()
    val audios = streams.filter { it.type == "Audio" }
    val subs = streams.filter { it.type == "Subtitle" }
    val preferred = audios.filter { sameLanguage(it.language, settings.audioLanguage) }
    val audio = (preferred.firstOrNull { it.isDefault } ?: preferred.firstOrNull())?.index
        ?: source?.defaultAudio
        ?: (audios.firstOrNull { it.isDefault } ?: audios.firstOrNull())?.index
    val spoken = audios.firstOrNull { it.index == audio }?.language
    val forced = subs.firstOrNull { it.isForced && sameLanguage(it.language, spoken) }
    val subtitle = if (settings.subtitlesOn) {
        val wanted = subs.filter { sameLanguage(it.language, settings.subtitleLanguage) }
        (wanted.firstOrNull { !it.isForced } ?: wanted.firstOrNull())?.index
            ?: source?.defaultSubtitle?.takeIf { d -> subs.any { it.index == d } }
            ?: forced?.index ?: -1
    } else {
        forced?.index ?: -1
    }
    return TrackChoice(audio, subtitle)
}

fun chooseSource(sources: List<MediaSource>, itemId: String): MediaSource? =
    sources.firstOrNull { it.id == itemId } ?: sources.firstOrNull { it.supportsDirectPlay } ?: sources.firstOrNull()

/** Null when the server offers no way to play this source. */
fun playMethod(source: MediaSource, forceTranscode: Boolean): PlayMethod? = when {
    !forceTranscode && source.supportsDirectPlay -> PlayMethod.DirectPlay
    source.transcodingUrl != null -> PlayMethod.Transcode
    !forceTranscode && source.supportsDirectStream -> PlayMethod.DirectStream
    else -> null
}

/**
 * Credentials travel in the Authorization header. StartTimeTicks must not be on an HLS URL:
 * Jellyfin copies the query to segment requests and then refuses them.
 */
fun cleanStreamUrl(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return url
    val builder = parsed.newBuilder()
    parsed.queryParameterNames
        .filter { n -> n.equals("api_key", true) || n.equals("ApiKey", true) || n.equals("StartTimeTicks", true) }
        .forEach { builder.removeAllQueryParameters(it) }
    return builder.build().toString()
}

fun isImageSubtitle(stream: MediaStream): Boolean =
    !stream.isTextSubtitle && stream.codec?.lowercase(Locale.ROOT) in setOf("pgssub", "pgs", "dvbsub", "dvdsub", "vobsub", "sub", "idx")

/** True when the server drew this subtitle into the picture. */
fun isBurnedIn(source: MediaSource?, index: Int, method: PlayMethod?): Boolean {
    if (method != PlayMethod.Transcode) return false
    val stream = source?.streams?.firstOrNull { it.index == index && it.type == "Subtitle" } ?: return false
    return stream.deliveryMethod == "Encode" || isImageSubtitle(stream)
}

/** Whether changing the subtitle needs a new stream from the server. */
fun subtitleNeedsReopen(source: MediaSource?, from: Int, to: Int, method: PlayMethod?): Boolean {
    if (isBurnedIn(source, from, method)) return true
    val stream = source?.streams?.firstOrNull { it.index == to && it.type == "Subtitle" } ?: return false
    if (method == PlayMethod.Transcode) return isImageSubtitle(stream) || stream.deliveryUrl == null
    return stream.isExternal && stream.deliveryUrl == null
}

/** Position of a Jellyfin stream among the tracks of its kind that live inside the file. */
fun embeddedOrdinal(source: MediaSource?, type: String, index: Int): Int? =
    source?.streams?.filter { it.type == type && !it.isExternal }?.indexOfFirst { it.index == index }?.takeIf { it >= 0 }

/** Stream index from a sidecar name such as "id.3.por.srt". */
fun sidecarIndex(fileName: String): Int? =
    fileName.removeSuffix(".srt").substringBeforeLast('.').substringAfterLast('.').toIntOrNull()

/** What a downloaded file can actually offer: sidecar subtitles, plus the tracks inside the file. */
fun localSource(source: MediaSource, sidecars: Set<Int>, transcoded: Boolean): MediaSource {
    val audio = source.streams.filter { it.type == "Audio" }
    val kept = audio.firstOrNull { it.index == source.defaultAudio } ?: audio.firstOrNull { it.isDefault } ?: audio.firstOrNull()
    return source.copy(
        streams = source.streams.mapNotNull { s ->
            when (s.type) {
                "Audio" -> s.takeIf { !transcoded || it == kept }
                "Subtitle" -> when {
                    s.index in sidecars -> s.copy(isExternal = true)
                    transcoded || s.isExternal -> null
                    else -> s
                }
                else -> s
            }
        },
    )
}

fun playbackInfoBody(
    userId: String,
    profile: JsonObject,
    mediaSourceId: String?,
    bitrate: Int,
    startMs: Long,
    tracks: TrackChoice?,
    forceTranscode: Boolean,
): JsonObject = buildJsonObject {
    put("UserId", userId)
    put("MaxStreamingBitrate", bitrate)
    put("StartTimeTicks", startMs * TICKS_PER_MS)
    mediaSourceId?.let { put("MediaSourceId", it) }
    tracks?.audio?.let { put("AudioStreamIndex", it) }
    tracks?.let { put("SubtitleStreamIndex", it.subtitle) }
    put("EnableDirectPlay", !forceTranscode)
    put("EnableDirectStream", !forceTranscode)
    put("EnableTranscoding", true)
    put("AllowVideoStreamCopy", !forceTranscode)
    put("AllowAudioStreamCopy", !forceTranscode)
    put("AutoOpenLiveStream", true)
    put("DeviceProfile", profile)
}

/** What identifies one playback on the server. */
data class ReportFacts(
    val itemId: String,
    val mediaSourceId: String,
    val playSessionId: String?,
    val method: PlayMethod,
    val liveStreamId: String? = null,
)

fun reportBody(
    facts: ReportFacts,
    positionMs: Long,
    paused: Boolean,
    tracks: TrackChoice,
    event: String? = null,
): JsonObject = buildJsonObject {
    put("ItemId", facts.itemId)
    put("MediaSourceId", facts.mediaSourceId)
    facts.playSessionId?.let { put("PlaySessionId", it) }
    facts.liveStreamId?.let { put("LiveStreamId", it) }
    put("PlayMethod", facts.method.name)
    put("PositionTicks", positionMs.coerceAtLeast(0) * TICKS_PER_MS)
    put("IsPaused", paused)
    put("CanSeek", true)
    tracks.audio?.let { put("AudioStreamIndex", it) }
    put("SubtitleStreamIndex", tracks.subtitle)
    event?.let { put("EventName", it) }
}

/** [requested] is the route's start position; -1 means resume. A nearly finished item starts over. */
fun startPosition(requested: Long, localMs: Long?, serverMs: Long, runtimeMs: Long): Long {
    if (requested >= 0) return requested
    val saved = localMs?.takeIf { it > 0 } ?: serverMs
    if (saved <= 0) return 0
    return if (runtimeMs > 0 && saved >= runtimeMs * 0.95) 0 else saved
}

/** Next in series order, crossing seasons. Specials only follow specials. */
fun nextEpisode(episodes: List<Item>, currentId: String): Item? {
    val current = episodes.firstOrNull { it.id == currentId } ?: return null
    val specials = current.parentIndex == 0
    val ordered = episodes.filter { (it.parentIndex == 0) == specials }
        .sortedWith(compareBy({ it.parentIndex ?: Int.MAX_VALUE }, { it.index ?: Int.MAX_VALUE }))
    val at = ordered.indexOfFirst { it.id == currentId }
    return ordered.getOrNull(at + 1)
}

enum class SkipKind { Intro, Recap, Credits }

data class Skip(val kind: SkipKind, val startMs: Long, val endMs: Long)

fun activeSkip(segments: List<MediaSegment>, positionMs: Long): Skip? = segments.firstNotNullOfOrNull { s ->
    val kind = when (s.type) { "Intro" -> SkipKind.Intro; "Recap" -> SkipKind.Recap; "Outro" -> SkipKind.Credits; else -> null }
    val start = s.startTicks / TICKS_PER_MS
    val end = s.endTicks / TICKS_PER_MS
    // Nothing to offer in the last second of a segment.
    if (kind != null && positionMs >= start && positionMs < end - 1_000) Skip(kind, start, end) else null
}

const val NEXT_CARD_TAIL_MS = 20_000L
const val NEXT_COUNTDOWN_SECONDS = 10

/** The next-episode card shows during the outro, or in the last seconds without one. */
fun inNextEpisodeWindow(segments: List<MediaSegment>, positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0) return false
    val outro = segments.firstOrNull { it.type == "Outro" }
    if (outro != null) return positionMs >= outro.startTicks / TICKS_PER_MS
    return durationMs - positionMs <= minOf(NEXT_CARD_TAIL_MS, durationMs / 4)
}

/** Media3 error codes 3xxx (parsing), 4xxx (decoding) and 5xxx (audio output) are worth a transcode. */
fun isDecodeFailure(errorCode: Int): Boolean = errorCode in 3000..5999

/** Sums double taps on one side while they keep coming. */
class SeekAccumulator(private val windowMs: Long = 700) {
    private var direction = 0
    private var total = 0
    private var last = 0L

    fun active(dir: Int, now: Long) = dir == direction && total != 0 && now - last <= windowMs

    /** Returns the accumulated seconds, signed like [dir]. */
    fun add(dir: Int, now: Long, step: Int = 10): Int {
        total = if (active(dir, now)) total + step * dir else step * dir
        direction = dir
        last = now
        return total
    }
}

fun timeText(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600
    val m = s % 3600 / 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", m, s % 60)
}
