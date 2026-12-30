package meulab.cinelume.feature.player

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** One video codec the device can decode, named as Jellyfin names it. */
data class VideoDecoderCaps(
    val codec: String,
    val maxLongSide: Int,
    val maxShortSide: Int = maxLongSide,
    /** Jellyfin numbering: H.264 51 is level 5.1, HEVC 153 is level 5.1. Null when unknown. */
    val maxLevel: Int? = null,
    val tenBit: Boolean = false,
    val hdr: Boolean = false,
)

/** What this device can play. Plain data, so the profile built from it can be tested. */
data class DeviceCapabilities(
    val video: List<VideoDecoderCaps>,
    /** Jellyfin audio codec names the device decodes or passes through. */
    val audio: Set<String>,
    val dolbyVision: Boolean = false,
)

private val SUBTITLE_TEXT = listOf("srt", "subrip", "vtt", "webvtt", "ass", "ssa")
private val SUBTITLE_IMAGE = listOf("pgssub", "pgs", "dvbsub", "dvdsub")

/** Container name (Jellyfin spelling) to the codecs Media3 can extract from it. */
private val CONTAINERS: List<Triple<String, Set<String>, Set<String>>> = listOf(
    Triple("mp4,m4v,mov", setOf("h264", "hevc", "av1", "vp9", "mpeg4"), setOf("aac", "mp3", "ac3", "eac3", "flac", "opus", "alac")),
    Triple("mkv", setOf("h264", "hevc", "av1", "vp8", "vp9", "mpeg4", "mpeg2video"), setOf("aac", "mp3", "mp2", "ac3", "eac3", "flac", "opus", "vorbis", "dts", "truehd", "pcm_s16le", "pcm_s24le")),
    Triple("webm", setOf("vp8", "vp9", "av1"), setOf("opus", "vorbis")),
    Triple("ts,mpegts", setOf("h264", "hevc", "mpeg2video"), setOf("aac", "mp3", "mp2", "ac3", "eac3", "dts")),
)

fun buildDeviceProfile(caps: DeviceCapabilities, maxBitrate: Int): JsonObject = buildJsonObject {
    val videoCodecs = caps.video.map { it.codec }.toSet()
    val pcm = setOf("pcm_s16le", "pcm_s24le")
    val audio = caps.audio + pcm
    put("Name", "Cinelume Android")
    put("MaxStreamingBitrate", maxBitrate)
    put("MaxStaticBitrate", maxBitrate)
    putJsonArray("DirectPlayProfiles") {
        CONTAINERS.forEach { (container, video, sound) ->
            val v = video.filter { it in videoCodecs }
            val a = sound.filter { it in audio }
            if (v.isNotEmpty() && a.isNotEmpty()) addJsonObject {
                put("Type", "Video")
                put("Container", container)
                put("VideoCodec", v.joinToString(","))
                put("AudioCodec", a.joinToString(","))
            }
        }
    }
    putJsonArray("TranscodingProfiles") {
        addJsonObject {
            put("Type", "Video")
            // Fragmented MP4 carries both H.264 and HEVC; MPEG-TS would break HEVC copy.
            put("Container", "mp4")
            put("Protocol", "hls")
            put("VideoCodec", listOf("h264", "hevc").filter { it in videoCodecs }.ifEmpty { listOf("h264") }.joinToString(","))
            put("AudioCodec", (listOf("aac") + listOf("ac3", "eac3").filter { it in audio }).joinToString(","))
            put("Context", "Streaming")
            put("MaxAudioChannels", "6")
            put("MinSegments", 2)
            put("BreakOnNonKeyFrames", false)
        }
    }
    putJsonArray("CodecProfiles") {
        caps.video.forEach { c ->
            addJsonObject {
                put("Type", "Video")
                put("Codec", c.codec)
                put("Conditions", conditions(c, caps.dolbyVision))
            }
        }
    }
    put("SubtitleProfiles", buildJsonArray {
        fun profile(format: String, method: String) = addJsonObject { put("Format", format); put("Method", method) }
        SUBTITLE_TEXT.forEach { profile(it, "External") }
        SUBTITLE_IMAGE.forEach { profile(it, "Embed"); profile(it, "Encode") }
    })
}

private fun conditions(c: VideoDecoderCaps, dolbyVision: Boolean): JsonArray = buildJsonArray {
    fun condition(condition: String, property: String, value: String) = add(
        buildJsonObject {
            put("Condition", condition); put("Property", property); put("Value", value); put("IsRequired", false)
        },
    )
    condition("LessThanEqual", "Width", c.maxLongSide.toString())
    // A portrait video swaps the sides, so height is only bounded by the long side.
    condition("LessThanEqual", "Height", c.maxLongSide.toString())
    c.maxLevel?.let { condition("LessThanEqual", "VideoLevel", it.toString()) }
    condition("LessThanEqual", "VideoBitDepth", if (c.tenBit) "10" else "8")
    condition("EqualsAny", "VideoRangeType", videoRanges(c, dolbyVision).joinToString("|"))
}

internal fun videoRanges(c: VideoDecoderCaps, dolbyVision: Boolean): List<String> = buildList {
    add("SDR")
    if (c.hdr) addAll(listOf("HDR10", "HDR10Plus", "HLG"))
    // Dolby Vision with a compatible base layer plays on any decoder that handles the base.
    add("DOVIWithSDR")
    if (c.hdr) addAll(listOf("DOVIWithHDR10", "DOVIWithHDR10Plus", "DOVIWithHLG"))
    if (dolbyVision && c.codec == "hevc") add("DOVI")
}
