package meulab.cinelume

import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.ServerAddress
import meulab.cinelume.core.serverUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerAddressTest {
    @Test fun bareHostTriesHttpsThenJellyfinPortThenHttp() = assertEquals(
        listOf("https://jellyfin.example", "http://jellyfin.example:8096", "http://jellyfin.example"),
        ServerAddress.candidates(" jellyfin.example/ "),
    )
    @Test fun explicitPortIsKept() = assertEquals(
        listOf("https://192.0.2.10:8096", "http://192.0.2.10:8096"), ServerAddress.candidates("192.0.2.10:8096"),
    )
    @Test fun schemeAndPathAreRespected() = assertEquals(
        listOf("https://media.example/jellyfin"), ServerAddress.candidates("https://media.example/jellyfin/web/index.html#!/home".substringBefore("/index")),
    )
    @Test fun nonsenseGivesNothing() {
        assertEquals(emptyList<String>(), ServerAddress.candidates("   "))
        assertEquals(emptyList<String>(), ServerAddress.candidates("my server"))
        assertEquals(emptyList<String>(), ServerAddress.candidates("ftp://host"))
        assertEquals(emptyList<String>(), ServerAddress.candidates("https://user:pw@host"))
    }
    @Test fun basePathSurvivesInRequests() = assertEquals(
        "https://media.example/jellyfin/Items/1?a=b%20c", serverUrl("https://media.example/jellyfin", "Items/1", "a" to "b c", "n" to null).toString(),
    )
    @Test fun identityHeaderEscapesQuotes() = assertEquals(
        "MediaBrowser Client=\"Cinelume\", Device=\"My%20%22phone%22\", DeviceId=\"d\", Version=\"1\", Token=\"t\"",
        ClientIdentity("d", "My \"phone\"", "1").header("t"),
    )
}
