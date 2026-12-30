package meulab.cinelume.player

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import meulab.cinelume.feature.player.DeviceCapabilities
import meulab.cinelume.feature.player.VideoDecoderCaps
import meulab.cinelume.feature.player.buildDeviceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {
    private val phone = DeviceCapabilities(
        video = listOf(VideoDecoderCaps("h264", 1920, maxLevel = 41), VideoDecoderCaps("hevc", 3840, maxLevel = 153, tenBit = true, hdr = true)),
        audio = setOf("aac", "mp3", "opus", "flac"),
    )

    private fun JsonObject.array(name: String): JsonArray = getValue(name).jsonArray
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonArray.objects() = map { it.jsonObject }

    private fun conditions(profile: JsonObject, codec: String) = profile.array("CodecProfiles").objects()
        .first { it.text("Codec") == codec }.array("Conditions").objects().associate { it.text("Property") to it.text("Value") }

    @Test fun directPlayOnlyOffersWhatTheDeviceDecodes() {
        val direct = buildDeviceProfile(phone, 8_000_000).array("DirectPlayProfiles").objects()
        val mkv = direct.first { it.text("Container") == "mkv" }
        assertEquals("h264,hevc", mkv.text("VideoCodec"))
        assertFalse(mkv.text("AudioCodec").contains("eac3"))
        assertTrue(mkv.text("AudioCodec").contains("aac"))
        assertTrue(direct.none { it.text("Container") == "webm" && it.text("VideoCodec").contains("vp9") })
    }

    @Test fun codecLimitsFollowTheDecoder() {
        val profile = buildDeviceProfile(phone, 8_000_000)
        val h264 = conditions(profile, "h264")
        assertEquals("1920", h264["Width"])
        assertEquals("41", h264["VideoLevel"])
        assertEquals("8", h264["VideoBitDepth"])
        assertFalse(h264.getValue("VideoRangeType").split('|').contains("HDR10"))
        val hevc = conditions(profile, "hevc")
        assertEquals("10", hevc["VideoBitDepth"])
        assertTrue(hevc.getValue("VideoRangeType").split('|').containsAll(listOf("HDR10", "HLG", "DOVIWithHDR10")))
        // Profile 5 has no base layer and needs real Dolby Vision.
        assertFalse(hevc.getValue("VideoRangeType").split('|').contains("DOVI"))
        val dolby = conditions(buildDeviceProfile(phone.copy(dolbyVision = true), 1), "hevc")
        assertTrue(dolby.getValue("VideoRangeType").split('|').contains("DOVI"))
    }

    @Test fun transcodingIsHlsFragmentedMp4() {
        val t = buildDeviceProfile(phone, 8_000_000).array("TranscodingProfiles").objects().single()
        assertEquals("hls", t.text("Protocol"))
        assertEquals("mp4", t.text("Container"))
        assertEquals("h264,hevc", t.text("VideoCodec"))
        assertEquals("aac", t.text("AudioCodec"))
        val noHevc = DeviceCapabilities(phone.video.take(1), setOf("aac", "ac3"))
        val other = buildDeviceProfile(noHevc, 1).array("TranscodingProfiles").objects().single()
        assertEquals("h264", other.text("VideoCodec"))
        assertEquals("aac,ac3", other.text("AudioCodec"))
    }

    @Test fun textSubtitlesAreExternalAndImageSubtitlesCanBeBurned() {
        val subs = buildDeviceProfile(phone, 1).array("SubtitleProfiles").objects().map { it.text("Format") to it.text("Method") }
        assertTrue("srt" to "External" in subs)
        assertTrue("ass" to "External" in subs)
        assertTrue(subs.indexOf("pgssub" to "Embed") in 0 until subs.indexOf("pgssub" to "Encode"))
    }
}
