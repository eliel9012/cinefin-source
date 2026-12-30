package meulab.cinelume.feature.search

import meulab.cinelume.core.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchStateTest {
    @Test
    fun recentTermsAreNewestFirstUniqueAndLimited() {
        val many = (1..MAX_RECENT + 3).fold(emptyList<String>()) { list, i -> addRecent(list, "term $i") }
        assertEquals(MAX_RECENT, many.size)
        assertEquals("term ${MAX_RECENT + 3}", many.first())
        assertEquals(listOf("Atlas", "tide"), addRecent(listOf("tide", "atlas"), " Atlas "))
        assertEquals(listOf("tide"), addRecent(listOf("tide"), "  "))
    }

    @Test
    fun oneFailedSectionKeepsTheOthers() {
        val state = SearchState.of(
            "a",
            listOf(
                SearchSection.Movies to Result.success(listOf(Item(id = "1"))),
                SearchSection.Songs to Result.failure(RuntimeException()),
                SearchSection.Series to Result.success(emptyList()),
            ),
        ) as SearchState.Ready
        assertEquals(setOf(SearchSection.Movies), state.sections.keys)
        assertTrue(state.error != null)
    }

    @Test
    fun nothingFoundWithAFailureIsAnErrorNotAnEmptyResult() {
        val state = SearchState.of("a", listOf(SearchSection.Movies to Result.failure(RuntimeException())))
        assertTrue(state is SearchState.Failed)
    }
}
