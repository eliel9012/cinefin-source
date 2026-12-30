package meulab.cinelume.login

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.JellyfinAuthApi
import meulab.cinelume.core.PublicServerInfo
import meulab.cinelume.core.QuickConnectState
import meulab.cinelume.feature.login.QUICK_ATTEMPTS
import meulab.cinelume.feature.login.QuickOutcome
import meulab.cinelume.feature.login.ServerLookup
import meulab.cinelume.feature.login.awaitQuickConnect
import meulab.cinelume.feature.login.findServer
import meulab.cinelume.feature.login.needsCleartextConsent
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private val down = ApiException.Unreachable(IOException())

class FindServerTest {
    private val api = JellyfinAuthApi(OkHttpClient(), ClientIdentity("d", "Phone", "1"))

    private fun lookup(response: MockResponse): Pair<ServerLookup, String> {
        val server = MockWebServer()
        server.start()
        server.enqueue(response)
        val address = server.url("/jellyfin").toString()
        val found = runBlocking { findServer(address, api::publicInfo) }
        assertEquals("/jellyfin/System/Info/Public", server.takeRequest().url.encodedPath)
        server.close()
        return found to address
    }

    @Test fun `accepts a jellyfin server under a base path`() {
        val (found, address) = lookup(MockResponse(body = """{"ProductName":"Jellyfin Server","ServerName":"Home"}"""))
        assertEquals(address, (found as ServerLookup.Found).server)
        assertEquals("Home", found.info.name)
    }

    @Test fun `rejects other products and web pages`() {
        assertEquals(ServerLookup.NotJellyfin, lookup(MockResponse(body = """{"ProductName":"Emby Server"}""")).first)
        assertEquals(ServerLookup.NotJellyfin, lookup(MockResponse(body = "<html></html>")).first)
        assertEquals(ServerLookup.NotJellyfin, lookup(MockResponse(code = 404)).first)
    }

    @Test fun `tries the candidates in order until one answers`() = runTest {
        val tried = mutableListOf<String>()
        val found = findServer("nas.local") {
            tried += it
            if (it.startsWith("https")) throw down
            PublicServerInfo(product = "Jellyfin Server")
        }
        assertEquals(listOf("https://nas.local", "http://nas.local:8096"), tried)
        assertEquals("http://nas.local:8096", (found as ServerLookup.Found).server)
    }

    @Test fun `tells apart bad input and silence`() = runTest {
        assertEquals(ServerLookup.BadAddress, findServer("not an address") { error("not called") })
        assertEquals(ServerLookup.Unreachable, findServer("nas.local") { throw down })
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class QuickConnectTest {
    private fun state(done: Boolean) = QuickConnectState("s", "123456", done)

    @Test fun `polls every three seconds until approved`() = runTest {
        var polls = 0
        assertEquals(QuickOutcome.Approved, awaitQuickConnect { state(++polls == 3) })
        assertEquals(9_000, currentTime)
    }

    @Test fun `a forgotten code and the time limit both expire`() = runTest {
        assertEquals(QuickOutcome.Expired, awaitQuickConnect { throw ApiException.Http(404) })
        var polls = 0
        assertEquals(QuickOutcome.Expired, awaitQuickConnect { polls++; state(false) })
        assertEquals(QUICK_ATTEMPTS, polls)
    }

    @Test fun `survives a short outage but not a long one`() = runTest {
        var polls = 0
        assertEquals(QuickOutcome.Approved, awaitQuickConnect { if (++polls < 5) throw down else state(true) })
        assertTrue(awaitQuickConnect { throw down } is QuickOutcome.Failed)
    }
}

class CleartextTest {
    @Test fun `http needs consent once per address`() {
        assertTrue(needsCleartextConsent("http://a", null))
        assertTrue(needsCleartextConsent("http://b", "http://a"))
        assertFalse(needsCleartextConsent("http://a", "http://a"))
        assertFalse(needsCleartextConsent("https://a", null))
    }
}
