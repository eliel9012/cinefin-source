package meulab.cinelume.offline

import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.feature.offline.OfflineStore
import meulab.cinelume.feature.offline.Record
import meulab.cinelume.feature.offline.offlineSections
import meulab.cinelume.feature.offline.ownerKey
import meulab.cinelume.feature.offline.safeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OfflineStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun record(id: String, type: String = "Movie", status: DownloadStatus = DownloadStatus.Done, item: Item = Item(id, "Name $id", type)) =
        Record(DownloadEntry(item, status))

    private fun file() = File(tmp.root, "index.json")

    @Test fun surviveReload() {
        OfflineStore(file()).edit { listOf(record("a"), record("b")) }
        assertEquals(listOf("a", "b"), OfflineStore(file()).records.value.map { it.id })
        assertFalse(File(tmp.root, "index.json.tmp").exists())
    }

    @Test fun oneBadRecordIsSkippedAndTheFileKept() {
        OfflineStore(file()).edit { listOf(record("a"), record("b")) }
        file().writeText(file().readText().replaceFirst("\"Done\"", "\"Nonsense\"").replaceFirst("\"status\":\"Nonsense\"", "\"status\":{}"))
        assertEquals(listOf("b"), OfflineStore(file()).records.value.map { it.id })
        assertTrue(tmp.root.list()!!.any { it.startsWith("index.json.corrupt-") })
    }

    @Test fun truncatedIndexKeepsTheWholeRecords() {
        val item = Item("a", "Curly } brace \" quote", "Movie")
        OfflineStore(file()).edit { listOf(record("a", item = item), record("b")) }
        val text = file().readText()
        file().writeText(text.substring(0, text.lastIndexOf("\"Id\":\"b\"") + 4))
        val read = OfflineStore(file()).records.value
        assertEquals(listOf("a"), read.map { it.id })
        assertEquals(item.name, read[0].entry.item.name)
    }

    @Test fun closedStoreWritesNothing() {
        val store = OfflineStore(file())
        store.edit { listOf(record("a")) }
        store.close()
        file().delete()
        store.edit { listOf(record("b")) }
        assertFalse(file().exists())
        assertFalse(store.ifPresent("b") {})
    }

    @Test fun accountsAndNamesStayApart() {
        assertNotEquals(ownerKey("http://a", "u1"), ownerKey("http://a", "u2"))
        assertNotEquals(ownerKey("http://a", "u1"), ownerKey("http://b", "u1"))
        assertEquals("abc-123", safeName("abc-123"))
        assertFalse(safeName("../../etc/passwd").contains('/'))
    }

    @Test fun sectionsGroupAndOrder() {
        fun episode(id: String, season: Int, number: Int) =
            record(id, item = Item(id, id, "Episode", seriesId = "s", seriesName = "Show", parentIndex = season, index = number))
        val sections = offlineSections(
            listOf(
                episode("special", 0, 1), episode("e2", 1, 2), episode("e1", 1, 1),
                record("t", "Audio"), record("m"), record("queued", status = DownloadStatus.Queued), record("bad", status = DownloadStatus.Failed),
            ),
        )
        assertEquals(listOf("queued", "bad"), sections.inProgress.map { it.id })
        assertEquals(listOf("m"), sections.movies.map { it.id })
        assertEquals(listOf(1, 0), sections.shows.single().seasons.map { it.number })
        assertEquals(listOf("e1", "e2"), sections.shows.single().seasons[0].episodes.map { it.id })
        assertEquals(listOf("t"), sections.albums.single().tracks.map { it.id })
    }
}
