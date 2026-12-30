package meulab.cinelume.offline

import kotlinx.coroutines.runBlocking
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.Session
import meulab.cinelume.feature.offline.NoSpaceException
import meulab.cinelume.feature.offline.OfflineStore
import meulab.cinelume.feature.offline.Record
import meulab.cinelume.feature.offline.Transfer
import meulab.cinelume.feature.offline.sendPendingPositions
import meulab.cinelume.feature.offline.shouldSendPosition
import meulab.cinelume.feature.offline.sidecarSubtitles
import meulab.cinelume.feature.offline.subtitleFileName
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class TransferTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private fun transfer(free: Long = Long.MAX_VALUE) = Transfer(http, "auth-header", freeSpace = { free })
    private fun part(text: String? = null) = File(tmp.root, "x.part").also { if (text != null) it.writeText(text) }
    private fun url() = server.url("/Items/1/Download")

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun answer(code: Int, body: String = "", vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { builder.addHeader(it.first, it.second) }
        server.enqueue(builder.build())
    }

    @Test fun resumesWithRangeAndIfRange() = runBlocking {
        answer(206, "world", "Content-Range" to "bytes 5-9/10", "ETag" to "\"v1\"")
        val part = part("hello")
        transfer().fetch(url(), part, "\"v1\"", 10, resumable = true)
        assertEquals("helloworld", part.readText())
        val sent = server.takeRequest()
        assertEquals("bytes=5-", sent.headers["Range"])
        assertEquals("\"v1\"", sent.headers["If-Range"])
        assertEquals("auth-header", sent.headers["Authorization"])
    }

    @Test fun aChangedFileStartsOver() = runBlocking {
        answer(200, "brand new", "ETag" to "\"v2\"")
        val part = part("hello")
        var validator: String? = null
        transfer().fetch(url(), part, "\"v1\"", 10, resumable = true, onValidator = { validator = it })
        assertEquals("brand new", part.readText())
        assertEquals("\"v2\"", validator)
    }

    @Test fun aDifferentSizeWithoutValidatorIsNotAppended() = runBlocking {
        answer(206, "xyz", "Content-Range" to "bytes 5-7/8")
        val part = part("hello")
        try {
            transfer().fetch(url(), part, null, 10, resumable = true)
            fail()
        } catch (e: IOException) {
            assertFalse(part.exists())
        }
    }

    @Test fun rangeRefusedOnACompleteFileIsSuccess() = runBlocking {
        answer(416, "", "Content-Range" to "bytes */5")
        val part = part("hello")
        transfer().fetch(url(), part, null, 5, resumable = true)
        assertEquals("hello", part.readText())
    }

    @Test fun transcodesNeverSendRange() = runBlocking {
        answer(200, "fresh")
        val part = part("old bytes")
        transfer().fetch(url(), part, null, null, resumable = false)
        assertNull(server.takeRequest().headers["Range"])
        assertEquals("fresh", part.readText())
    }

    @Test fun noSpaceAndRefusalAreReported() = runBlocking {
        answer(200, "data")
        try { transfer(free = 1000).fetch(url(), part(), null, null, resumable = true); fail() } catch (_: NoSpaceException) {}
        answer(403)
        try { transfer().fetch(url(), part(), null, null, resumable = true); fail() } catch (e: ApiException.Http) { assertEquals(403, e.code) }
    }

    @Test fun positionRules() {
        assertTrue(shouldSendPosition(100, 100, null, 5_000))
        assertFalse(shouldSendPosition(100, 900, null, 5_000))
        assertFalse(shouldSendPosition(100, 900, 6_000, 5_000))
        assertTrue(shouldSendPosition(100, 900, 4_000, 5_000))
    }

    @Test fun sendsOnlyPositionsTheServerDidNotOutrun() = runBlocking {
        val api = JellyfinApi(Session(server.url("/").toString().trimEnd('/'), "s", "u1", "u", "t"), http, ClientIdentity("d", "n", "1"))
        val store = OfflineStore(File(tmp.root, "i.json"))
        fun pending(id: String) = Record(
            DownloadEntry(Item(id, id, "Movie"), DownloadStatus.Done, localPositionMs = 60_000, positionPending = true),
            serverTicks = 0, positionAt = 1_700_000_000_000,
        )
        store.edit { listOf(pending("a"), pending("b")) }
        answer(200, """{"Id":"a","UserData":{"PlaybackPositionTicks":0}}""")
        answer(204)
        answer(200, """{"Id":"b","UserData":{"PlaybackPositionTicks":900000000,"LastPlayedDate":"2030-01-01T00:00:00Z"}}""")
        assertTrue(sendPendingPositions(api, http, store))
        server.takeRequest()
        val report = server.takeRequest()
        assertEquals("/Sessions/Playing/Stopped", report.url.encodedPath)
        assertTrue(report.body!!.utf8().contains("\"PositionTicks\":600000000"))
        assertEquals(3, server.requestCount)
        assertFalse(store.records.value.any { it.entry.positionPending })
        assertEquals(90_000, store["b"]!!.entry.localPositionMs)
    }

    @Test fun sidecarsAreTheOnesTheFileWouldLose() {
        val embedded = MediaStream(index = 2, type = "Subtitle", isTextSubtitle = true, language = "eng")
        val external = embedded.copy(index = 3, isExternal = true, language = "../x")
        val image = MediaStream(index = 4, type = "Subtitle", isExternal = true)
        val all = listOf(embedded, external, image)
        assertEquals(listOf(external), sidecarSubtitles(all, transcoded = false))
        assertEquals(listOf(embedded, external), sidecarSubtitles(all, transcoded = true))
        assertEquals("id.3.x.srt", subtitleFileName("id", external))
    }
}
