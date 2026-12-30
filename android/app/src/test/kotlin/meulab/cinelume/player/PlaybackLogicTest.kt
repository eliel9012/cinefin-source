package meulab.cinelume.player

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaSegment
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.Settings
import meulab.cinelume.feature.player.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLogicTest {
    private val source = MediaSource(
        id = "s",
        defaultAudio = 1,
        streams = listOf(
            MediaStream(index = 0, type = "Video"),
            MediaStream(index = 1, type = "Audio", language = "eng", isDefault = true),
            MediaStream(index = 2, type = "Audio", language = "por"),
            MediaStream(index = 3, type = "Subtitle", codec = "subrip", language = "eng", isForced = true, isTextSubtitle = true, deliveryUrl = "/a"),
            MediaStream(index = 4, type = "Subtitle", codec = "subrip", language = "por", isTextSubtitle = true, deliveryUrl = "/b"),
            MediaStream(index = 5, type = "Subtitle", codec = "PGSSUB", language = "por"),
        ),
    )

    @Test fun preferredLanguagesMatchAcrossIsoForms() {
        val choice = chooseTracks(source, Settings(audioLanguage = "pt", subtitleLanguage = "pt", subtitlesOn = true))
        assertEquals(TrackChoice(2, 4), choice)
        assertTrue(sameLanguage("de", "ger"))
        assertFalse(sameLanguage("", ""))
    }

    @Test fun withSubtitlesOffOnlyForcedOnesOfTheSpokenLanguageStay() {
        assertEquals(TrackChoice(1, 3), chooseTracks(source, Settings()))
        assertEquals(TrackChoice(2, -1), chooseTracks(source, Settings(audioLanguage = "pt")))
    }

    @Test fun credentialsAndStartTicksLeaveStreamUrls() {
        assertEquals(
            "https://h/jf/videos/1/master.m3u8?PlaySessionId=p",
            cleanStreamUrl("https://h/jf/videos/1/master.m3u8?api_key=secret&PlaySessionId=p&StartTimeTicks=5&ApiKey=x"),
        )
    }

    @Test fun methodPrefersDirectPlayAndForcingSkipsIt() {
        val s = MediaSource(supportsDirectPlay = true, supportsDirectStream = true, transcodingUrl = "/t")
        assertEquals(PlayMethod.DirectPlay, playMethod(s, false))
        assertEquals(PlayMethod.Transcode, playMethod(s, true))
        assertEquals(PlayMethod.DirectStream, playMethod(MediaSource(supportsDirectStream = true), false))
        assertNull(playMethod(MediaSource(supportsDirectStream = true), true))
    }

    @Test fun burnedAndImageSubtitlesNeedANewStream() {
        assertTrue(subtitleNeedsReopen(source, -1, 5, PlayMethod.Transcode))
        assertTrue(subtitleNeedsReopen(source, 5, -1, PlayMethod.Transcode))
        assertFalse(subtitleNeedsReopen(source, -1, 4, PlayMethod.Transcode))
        assertFalse(subtitleNeedsReopen(source, -1, 5, PlayMethod.DirectPlay))
        assertEquals(2, embeddedOrdinal(source, "Subtitle", 5))
    }

    @Test fun forcedTranscodeBodyForbidsCopies() {
        val body = playbackInfoBody("u", JsonObject(emptyMap()), "s", 5, 2_000, TrackChoice(2, -1), true)
        fun v(n: String) = body.getValue(n).jsonPrimitive.content
        assertEquals("20000000", v("StartTimeTicks"))
        assertEquals("false", v("EnableDirectPlay"))
        assertEquals("false", v("AllowVideoStreamCopy"))
        assertEquals("false", v("AllowAudioStreamCopy"))
        assertEquals("-1", v("SubtitleStreamIndex"))
    }

    @Test fun bitrateFollowsTheNetworkUnlessPicked() {
        val settings = Settings(maxBitrateWifi = 0, maxBitrateMobile = 4_000_000)
        assertEquals(UNLIMITED_BITRATE, maxBitrate(settings, false, null))
        assertEquals(4_000_000, maxBitrate(settings, true, null))
        assertEquals(UNLIMITED_BITRATE, maxBitrate(settings, true, 0))
    }

    @Test fun resumePosition() {
        assertEquals(0, startPosition(0, 500, 900, 1_000_000))
        assertEquals(500, startPosition(-1, 500, 900, 1_000_000))
        assertEquals(900, startPosition(-1, null, 900, 1_000_000))
        assertEquals(0, startPosition(-1, null, 990_000, 1_000_000))
    }

    @Test fun nextEpisodeCrossesSeasonsAndSkipsSpecials() {
        fun ep(id: String, season: Int, n: Int) = Item(id = id, type = "Episode", parentIndex = season, index = n)
        val all = listOf(ep("x", 0, 1), ep("b", 1, 2), ep("a", 1, 1), ep("c", 2, 1))
        assertEquals("b", nextEpisode(all, "a")?.id)
        assertEquals("c", nextEpisode(all, "b")?.id)
        assertNull(nextEpisode(all, "c"))
        assertNull(nextEpisode(all, "x"))
    }

    @Test fun skipButtonAndNextCardWindows() {
        val segments = listOf(
            MediaSegment("Intro", 5 * 10_000_000L, 12 * 10_000_000L),
            MediaSegment("Outro", 52 * 10_000_000L, 60 * 10_000_000L),
        )
        assertEquals(SkipKind.Intro, activeSkip(segments, 6_000)?.kind)
        assertNull(activeSkip(segments, 11_500))
        assertEquals(SkipKind.Credits, activeSkip(segments, 53_000)?.kind)
        assertTrue(inNextEpisodeWindow(segments, 52_000, 60_000))
        assertFalse(inNextEpisodeWindow(segments, 45_000, 60_000))
        assertTrue(inNextEpisodeWindow(emptyList(), 1_190_000, 1_200_000))
        assertFalse(inNextEpisodeWindow(emptyList(), 1_000_000, 1_200_000))
    }

    @Test fun doubleTapsAddUpOnOneSide() {
        val seeks = SeekAccumulator()
        assertEquals(10, seeks.add(1, 0))
        assertEquals(20, seeks.add(1, 300))
        assertEquals(-10, seeks.add(-1, 400))
        assertEquals(-10, seeks.add(-1, 2_000))
    }

    @Test fun settingsCodesMatchFileCodes() {
        listOf("fra" to "fre", "deu" to "ger", "zho" to "chi", "por" to "pt", "eng" to "en").forEach { (setting, file) ->
            assertTrue("$setting $file", sameLanguage(setting, file))
        }
    }

    @Test fun downloadedFilesOfferOnlyWhatTheyCarry() {
        assertEquals(4, sidecarIndex("abc.4.por.srt"))
        val original = localSource(source, emptySet(), transcoded = false)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), original.streams.map { it.index })
        val smaller = localSource(source, setOf(3, 4), transcoded = true)
        assertEquals(listOf(0, 1, 3, 4), smaller.streams.map { it.index })
        assertTrue(smaller.streams.filter { it.type == "Subtitle" }.all { it.isExternal })
    }

    @Test fun timeFormatting() {
        assertEquals("0:05", timeText(5_000))
        assertEquals("1:02:03", timeText(3_723_000))
    }
}
