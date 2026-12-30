package meulab.cinelume.feature.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel as PL
import android.media.MediaCodecList
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.common.AudioAttributes

private val VIDEO_MIMES = mapOf(
    "video/avc" to "h264", "video/hevc" to "hevc", "video/x-vnd.on2.vp8" to "vp8",
    "video/x-vnd.on2.vp9" to "vp9", "video/av01" to "av1", "video/mpeg2" to "mpeg2video", "video/mp4v-es" to "mpeg4",
)

private val AUDIO_MIMES = mapOf(
    "audio/mp4a-latm" to "aac", "audio/mpeg" to "mp3", "audio/mpeg-l2" to "mp2", "audio/opus" to "opus",
    "audio/flac" to "flac", "audio/vorbis" to "vorbis", "audio/ac3" to "ac3", "audio/eac3" to "eac3",
    "audio/vnd.dts" to "dts", "audio/true-hd" to "truehd", "audio/alac" to "alac",
)

private val PASSTHROUGH = listOf(
    "ac3" to MimeTypes.AUDIO_AC3, "eac3" to MimeTypes.AUDIO_E_AC3,
    "dts" to MimeTypes.AUDIO_DTS, "truehd" to MimeTypes.AUDIO_TRUEHD,
)

private val AVC_LEVELS = mapOf(
    PL.AVCLevel3 to 30, PL.AVCLevel31 to 31, PL.AVCLevel32 to 32, PL.AVCLevel4 to 40, PL.AVCLevel41 to 41,
    PL.AVCLevel42 to 42, PL.AVCLevel5 to 50, PL.AVCLevel51 to 51, PL.AVCLevel52 to 52,
    PL.AVCLevel6 to 60, PL.AVCLevel61 to 61, PL.AVCLevel62 to 62,
)

private val HEVC_LEVELS = listOf(
    PL.HEVCMainTierLevel3 to 90, PL.HEVCMainTierLevel31 to 93, PL.HEVCMainTierLevel4 to 120,
    PL.HEVCMainTierLevel41 to 123, PL.HEVCMainTierLevel5 to 150, PL.HEVCMainTierLevel51 to 153,
    PL.HEVCMainTierLevel52 to 156, PL.HEVCMainTierLevel6 to 180, PL.HEVCMainTierLevel61 to 183,
    PL.HEVCMainTierLevel62 to 186, PL.HEVCHighTierLevel4 to 120, PL.HEVCHighTierLevel41 to 123,
    PL.HEVCHighTierLevel5 to 150, PL.HEVCHighTierLevel51 to 153, PL.HEVCHighTierLevel52 to 156,
    PL.HEVCHighTierLevel6 to 180, PL.HEVCHighTierLevel61 to 183, PL.HEVCHighTierLevel62 to 186,
).toMap()

/** Reads the real decoders of this device. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun readDeviceCapabilities(context: Context): DeviceCapabilities {
    val decoders = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList())
    val video = VIDEO_MIMES.mapNotNull { (mime, name) -> videoCaps(decoders, mime, name) }
    val audio = AUDIO_MIMES.filterKeys { mime -> decoders.any { info -> info.supportedTypes.any { it.equals(mime, true) } } }
        .values.toMutableSet()
    val out = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
    PASSTHROUGH.forEach { (name, mime) ->
        val format = Format.Builder().setSampleMimeType(mime).setSampleRate(48_000).setChannelCount(6).setPcmEncoding(C.ENCODING_INVALID).build()
        if (runCatching { out.isPassthroughPlaybackSupported(format, AudioAttributes.DEFAULT) }.getOrDefault(false)) audio.add(name)
    }
    val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    @Suppress("DEPRECATION")
    val displayDolby = display?.hdrCapabilities?.supportedHdrTypes?.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) == true
    val dolby = displayDolby && decoders.any { info -> info.supportedTypes.any { it.equals("video/dolby-vision", true) } }
    return DeviceCapabilities(video, audio, dolby)
}

private fun videoCaps(decoders: List<MediaCodecInfo>, mime: String, name: String): VideoDecoderCaps? {
    var long = 0
    var short = 0
    var level: Int? = null
    var tenBit = false
    var hdr = false
    for (info in decoders) {
        val type = info.supportedTypes.firstOrNull { it.equals(mime, true) } ?: continue
        val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull() ?: continue
        val v = caps.videoCapabilities ?: continue
        val w = v.supportedWidths.upper
        val h = v.supportedHeights.upper
        long = maxOf(long, w, h)
        short = maxOf(short, minOf(w, h))
        for (p in caps.profileLevels) {
            val l = when (name) { "h264" -> AVC_LEVELS[p.level]; "hevc" -> HEVC_LEVELS[p.level]; else -> null }
            if (l != null) level = maxOf(level ?: 0, l)
            when {
                name == "h264" && p.profile == PL.AVCProfileHigh10 -> tenBit = true
                name == "hevc" && p.profile == PL.HEVCProfileMain10 -> tenBit = true
                name == "hevc" && (p.profile == PL.HEVCProfileMain10HDR10 || p.profile == PL.HEVCProfileMain10HDR10Plus) -> { tenBit = true; hdr = true }
                name == "vp9" && (p.profile == PL.VP9Profile2 || p.profile == PL.VP9Profile3) -> tenBit = true
                name == "vp9" && (p.profile == PL.VP9Profile2HDR || p.profile == PL.VP9Profile2HDR10Plus) -> { tenBit = true; hdr = true }
                name == "av1" && p.profile == PL.AV1ProfileMain10 -> tenBit = true
                name == "av1" && (p.profile == PL.AV1ProfileMain10HDR10 || p.profile == PL.AV1ProfileMain10HDR10Plus) -> { tenBit = true; hdr = true }
            }
        }
    }
    // HEVC decoders that do 10-bit also decode the HDR transfer functions; the screen tone-maps.
    if (tenBit && name != "h264") hdr = true
    return if (long == 0) null else VideoDecoderCaps(name, long, short, level, tenBit, hdr)
}
