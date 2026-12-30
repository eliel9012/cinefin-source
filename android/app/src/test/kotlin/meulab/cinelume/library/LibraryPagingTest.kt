package meulab.cinelume.feature.library

import kotlinx.coroutines.runBlocking
import meulab.cinelume.core.ClientIdentity
import meulab.cinelume.core.Item
import meulab.cinelume.core.ItemsPage
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.Session
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPagingTest {
    private fun page(total: Int, vararg ids: String) = ItemsPage(ids.map { Item(id = it) }, total)

    @Test
    fun repeatedItemsAreShownOnceButStillAdvanceTheOffset() {
        val paged = Paged().appended(page(5, "a", "b")).appended(page(5, "b", "c"))
        assertEquals(listOf("a", "b", "c"), paged.items.map { it.id })
        assertEquals(4, paged.next)
        assertTrue(paged.canLoadMore)
    }

    @Test
    fun anEmptyPageEndsAListThatPromisedMore() {
        assertFalse(Paged().appended(page(5, "a")).appended(page(5)).canLoadMore)
    }

    @Test
    fun aFailedPageStopsAutomaticLoading() {
        assertFalse(Paged().appended(page(5, "a")).requested().failed(RuntimeException()).canLoadMore)
    }

    @Test
    fun leavingNameOrderDropsTheLetter() {
        val query = LibraryQuery("lib", "movies", letter = "C")
        val dated = query.sortedBy(SortField.Added)
        assertNull(dated.letter)
        assertTrue(dated.descending)
    }

    @Test
    fun collectionsKeepTheServerOrder() {
        val params = LibraryQuery("set", "BoxSet").params(0).toMap()
        assertNull(params["sortBy"])
        assertNull(params["includeItemTypes"])
        assertEquals(false, params["recursive"])
    }

    @Test
    fun theRequestCarriesSortFiltersAndPage() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"Items":[],"TotalRecordCount":0}""").build())
            val session = Session(server.url("/").toString().trimEnd('/'), "Test", "u1", "demo", "token")
            val api = JellyfinApi(session, OkHttpClient(), ClientIdentity("d", "n", "1"))
            val query = LibraryQuery("lib", "tvshows", watched = Watched.Unwatched, favorites = true, genre = "Drama", letter = NUMBERS)

            api.items(*query.params(60))

            val url = server.takeRequest().url
            fun q(name: String) = url.queryParameter(name)
            assertEquals("Series", q("includeItemTypes"))
            assertEquals("true", q("recursive"))
            assertEquals("SortName", q("sortBy"))
            assertEquals("Ascending", q("sortOrder"))
            assertEquals("60", q("startIndex"))
            assertEquals("60", q("limit"))
            assertEquals("false", q("isPlayed"))
            assertEquals("true", q("isFavorite"))
            assertEquals("Drama", q("genres"))
            assertEquals("A", q("nameLessThan"))
            assertNull(q("nameStartsWith"))
        }
    }
}
