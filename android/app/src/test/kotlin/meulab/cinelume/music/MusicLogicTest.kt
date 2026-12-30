package meulab.cinelume.music

import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.LyricLine
import meulab.cinelume.core.Lyrics
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.Session
import meulab.cinelume.feature.music.FailureBudget
import meulab.cinelume.feature.music.ReportKind
import meulab.cinelume.feature.music.ReportTracker
import meulab.cinelume.feature.music.clock
import meulab.cinelume.feature.music.deviceId
import meulab.cinelume.feature.music.discs
import meulab.cinelume.feature.music.lyricsText
import meulab.cinelume.feature.music.playsDirectly
import meulab.cinelume.feature.music.shuffledFrom
import meulab.cinelume.feature.music.songStream
import meulab.cinelume.feature.music.unshuffled
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MusicLogicTest {
    private val identity = ClientIdentity("device 1", "Phone", "1.0")
    private val api = JellyfinApi(Session("http://host:8096/jf", "s", "u1", "n", "secret-token"), OkHttpClient(), identity)

    private fun source(container: String, codec: String) =
        MediaSource(container = container, streams = listOf(MediaStream(type = "Audio", codec = codec)))

    @Test
    fun choosesBetweenTheFileAndATranscode() {
        assertTrue(playsDirectly(null))
        assertTrue(playsDirectly(source("mov,mp4,m4a,3gp,3g2,mj2", "aac")))
        assertTrue(playsDirectly(source("flac", "flac")))
        assertTrue(playsDirectly(source("wav", "pcm_s16le")))
        assertFalse(playsDirectly(source("mov,mp4,m4a", "alac")))
        assertFalse(playsDirectly(source("asf", "wmav2")))
        assertFalse(playsDirectly(source("ape", "ape")))
    }

    @Test
    fun streamUrlsKeepTheServerPathAndCarryNoToken() {
        val direct = songStream(api, Item("a1"), "d")
        assertEquals("http://host:8096/jf/Audio/a1/stream?static=true", direct.url)
        assertNull(direct.mimeType)

        val converted = songStream(api, Item("a1", mediaSources = listOf(source("asf", "wmav2"))), "device 1")
        assertTrue(converted.transcoded)
        assertTrue(converted.url.startsWith("http://host:8096/jf/Audio/a1/universal?"))
        assertTrue("transcodingProtocol=hls" in converted.url)
        assertFalse("secret-token" in converted.url + direct.url)
    }

    @Test
    fun readsTheDeviceIdBackFromTheHeader() {
        assertEquals("device%201", deviceId(identity.header("t")))
    }

    @Test
    fun shufflingStartsWithTheChosenSongAndKeepsEverySong() {
        val order = shuffledFrom(listOf("a", "b", "c", "d"), 2, Random(1))
        assertEquals("c", order.first())
        assertEquals(listOf("a", "b", "c", "d"), order.sorted())
    }

    @Test
    fun unshufflingRestoresTheOrderAroundThePlayingSong() {
        // "b" was removed and "x" added while shuffled.
        val (before, after) = unshuffled(listOf("c", "x", "d", "a"), 0, listOf("a", "b", "c", "d"))
        assertEquals(listOf("a"), before)
        assertEquals(listOf("d", "x"), after)
    }

    @Test
    fun threeFailuresInARowStop() {
        val budget = FailureBudget()
        assertTrue(budget.failed())
        assertTrue(budget.failed())
        assertFalse(budget.failed())
        budget.succeeded()
        assertTrue(budget.failed())
    }

    @Test
    fun reportsStartProgressAndStoppedPerSong() {
        val sent = mutableListOf<String>()
        val tracker = ReportTracker<String> { kind, song, position, _ -> sent += "${kind.name} $song $position" }
        tracker.update("a", 0, false)
        tracker.update("a", 10_000, false)
        tracker.finished(30_000)
        tracker.update("b", 0, false)
        tracker.update("c", 500, false)
        tracker.update(null, 40_000, false)
        tracker.update(null, 0, false)
        assertEquals(
            listOf(
                "${ReportKind.Start} a 0", "${ReportKind.Progress} a 10000", "${ReportKind.Stopped} a 30000",
                "${ReportKind.Start} b 0", "${ReportKind.Stopped} b 0",
                "${ReportKind.Start} c 500", "${ReportKind.Stopped} c 40000",
            ),
            sent,
        )
    }

    @Test
    fun timedLyricsFollowThePosition() {
        val words = lyricsText(Lyrics(listOf(LyricLine("one", 10_000_000), LyricLine("two", 50_000_000), LyricLine("", 90_000_000))))!!
        assertTrue(words.synced)
        assertEquals(listOf("one", "two"), words.lines)
        assertEquals(-1, words.lineAt(500))
        assertEquals(0, words.lineAt(1_000))
        assertEquals(1, words.lineAt(60_000))
    }

    @Test
    fun identicalStampsAreNotSynchronizationAndNothingIsNoLyrics() {
        assertFalse(lyricsText(Lyrics(listOf(LyricLine("one", 0), LyricLine("two", 0))))!!.synced)
        assertNull(lyricsText(Lyrics(listOf(LyricLine("  ")))))
    }

    @Test
    fun formatsTimes() {
        assertEquals("0:07", clock(7_900))
        assertEquals("3:07", clock(187_000))
        assertEquals("1:02:03", clock(3_723_000))
    }

    @Test
    fun discHeadersOnlyForSeveralDiscs() {
        val one = listOf(Item("a", parentIndex = 1), Item("b"))
        assertEquals(listOf(null to one), discs(one))
        val two = listOf(Item("a", parentIndex = 1), Item("b", parentIndex = 2))
        assertEquals(listOf(1, 2), discs(two).map { it.first })
    }
}
