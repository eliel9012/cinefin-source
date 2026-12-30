package meulab.cinelume.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.Session
import meulab.cinelume.feature.player.PlayMethod
import meulab.cinelume.feature.player.ReportFacts
import meulab.cinelume.feature.player.ReportSession
import meulab.cinelume.feature.player.TrackChoice
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ReportSessionTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun session(method: PlayMethod, onUnauthorized: () -> Unit = {}) = ReportSession(
        JellyfinApi(Session(server.url("/").toString().trimEnd('/'), "s", "u", "n", "t"), OkHttpClient(), ClientIdentity("d", "dev", "1")),
        scope, ReportFacts("item", "source", "play", method), { onUnauthorized() },
    )

    private fun paths(count: Int) = List(count) { server.takeRequest().let { it.method + " " + it.url.encodedPath } }

    @Test fun aFailedStartIsRetriedAndStopEndsTheEncoder() = runBlocking {
        server.enqueue(MockResponse(code = 500))
        repeat(4) { server.enqueue(MockResponse(code = 204)) }
        val report = session(PlayMethod.Transcode)
        val tracks = TrackChoice(1, -1)
        report.start(0, tracks)
        report.progress(1_000, false, tracks)
        var delivered = false
        report.stop(2_000, tracks) { delivered = it }.join()
        report.progress(3_000, false, tracks)
        assertEquals(
            listOf(
                "POST /Sessions/Playing", "POST /Sessions/Playing", "POST /Sessions/Playing/Progress",
                "POST /Sessions/Playing/Stopped", "DELETE /Videos/ActiveEncodings",
            ),
            paths(5),
        )
        assertTrue(delivered)
        assertEquals(5, server.requestCount)
    }

    @Test fun directPlayHasNoEncoderToStopAndAbandonSaysNothing() = runBlocking {
        server.enqueue(MockResponse(code = 204))
        session(PlayMethod.DirectPlay).stop(5, TrackChoice(null, -1)).join()
        listOf(session(PlayMethod.DirectPlay).abandon()).joinAll()
        assertEquals(listOf("POST /Sessions/Playing/Stopped"), paths(1))
        assertEquals(1, server.requestCount)
    }
}
