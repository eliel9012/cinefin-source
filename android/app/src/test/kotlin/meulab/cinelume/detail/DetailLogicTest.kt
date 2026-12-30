package meulab.cinelume.detail

import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.UserData
import meulab.cinelume.feature.detail.DownloadUi
import meulab.cinelume.feature.detail.clock
import meulab.cinelume.feature.detail.downloadUi
import meulab.cinelume.feature.detail.episodesToDownload
import meulab.cinelume.feature.detail.nextEpisode
import meulab.cinelume.feature.detail.pickSeason
import meulab.cinelume.feature.detail.remainingMinutes
import meulab.cinelume.feature.detail.technicalChips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

private fun episode(id: String, played: Boolean = false, position: Long = 0, season: Int = 1) = Item(
    id = id, type = "Episode", parentIndex = season, seasonId = "s$season", runTimeTicks = 600_000_000L * 10,
    userData = UserData(positionTicks = position, played = played),
)

class NextEpisodeTest {
    @Test fun `the one in progress wins`() =
        assertEquals("b", nextEpisode(listOf(episode("a"), episode("b", position = 10_000)))?.id)

    @Test fun `continues after the last watched, even with a gap before it`() =
        assertEquals("d", nextEpisode(listOf(episode("a"), episode("b", played = true), episode("c", played = true), episode("d")))?.id)

    @Test fun `falls back to the gap, then to the first`() {
        assertEquals("a", nextEpisode(listOf(episode("a"), episode("b", played = true)))?.id)
        assertEquals("a", nextEpisode(listOf(episode("a", played = true), episode("b", played = true)))?.id)
        assertNull(nextEpisode(emptyList()))
    }

    @Test fun `specials are skipped while there is anything else`() {
        assertEquals("a", nextEpisode(listOf(episode("x", season = 0), episode("a")))?.id)
        assertEquals("x", nextEpisode(listOf(episode("x", season = 0)))?.id)
    }

    @Test fun `season choice is kept, else follows the next episode`() {
        val seasons = listOf(Item("s0", index = 0), Item("s1", index = 1), Item("s2", index = 2))
        assertEquals("s2", pickSeason(seasons, "s2", episode("a")))
        assertEquals("s1", pickSeason(seasons, "gone", episode("a")))
        assertEquals("s1", pickSeason(seasons, null, null))
    }
}

class DownloadLogicTest {
    private fun entry(id: String, status: DownloadStatus, bytes: Long = 0, total: Long? = null) =
        DownloadEntry(Item(id), status, bytes, total)

    @Test fun `button state follows the entry`() {
        assertEquals(DownloadUi.None, downloadUi(null))
        assertEquals(DownloadUi.Running(25), downloadUi(entry("a", DownloadStatus.Running, 25, 100)))
        assertEquals(DownloadUi.Running(null), downloadUi(entry("a", DownloadStatus.Running, 25)))
        assertEquals(DownloadUi.Done, downloadUi(entry("a", DownloadStatus.Done)))
    }

    @Test fun `a season download skips what is held but retries failures`() {
        val entries = listOf(entry("a", DownloadStatus.Done), entry("b", DownloadStatus.Failed))
        assertEquals(listOf("b", "c"), episodesToDownload(listOf(Item("a"), Item("b"), Item("c")), entries).map { it.id })
    }
}

class FormatTest {
    @Test fun `clock and remaining time`() {
        assertEquals("2:03", clock(123_000))
        assertEquals("1:02:03", clock(3_723_000))
        assertEquals(10, remainingMinutes(episode("a", position = 10_000)))
    }

    @Test fun `technical chips come from the default streams`() {
        val source = MediaSource(
            container = "mkv,webm", bitrate = 24_000_000, defaultAudio = 2,
            streams = listOf(
                MediaStream(0, "Video", "hevc", width = 3840, height = 1600, videoRangeType = "HDR10"),
                MediaStream(1, "Audio", "aac"),
                MediaStream(2, "Audio", "eac3"),
            ),
        )
        assertEquals(listOf("4K", "HEVC", "HDR10", "EAC3", "24.0 Mbps", "MKV"), technicalChips(source, Locale.US))
        assertEquals(emptyList<String>(), technicalChips(null, Locale.US))
    }
}
