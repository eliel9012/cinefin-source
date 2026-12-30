package meulab.cinelume.feature.home

import meulab.cinelume.core.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HomeStateTest {
    private fun item(id: String, collection: String? = null) = Item(id = id, collectionType = collection)
    private val libraries = listOf(item("m", "movies"), item("b", "boxsets"), item("p", "playlists"), item("x", "music"))

    @Test
    fun recentRailsSkipCollectionsPlaylistsAndHiddenLibraries() {
        val state = HomeState().libraries(Result.success(libraries), hidden = setOf("x"))
        assertEquals(listOf("m"), state.libraries.map { it.id })
    }

    @Test
    fun aFailedReloadKeepsTheOldRail() {
        val loaded = HomeState()
            .resume(Result.success(listOf(item("1"))))
            .libraries(Result.success(libraries), emptySet())
            .latest("m", Result.success(listOf(item("2"))))
            .finished()
        val reloaded = loaded.started()
            .resume(Result.failure(RuntimeException()))
            .libraries(Result.failure(RuntimeException()), emptySet())
            .latest("m", Result.failure(RuntimeException()))
        assertEquals(loaded.resume, reloaded.resume)
        assertEquals(loaded.latest, reloaded.latest)
        assertEquals(loaded.libraries, reloaded.libraries)
        assertNotNull(reloaded.error)
        assertNull(reloaded.started().error)
    }

    @Test
    fun hidingALibraryRemovesItsRail() {
        val state = HomeState()
            .libraries(Result.success(libraries), emptySet())
            .latest("x", Result.success(listOf(item("song"))))
            .libraries(Result.success(libraries), setOf("x"))
        assertEquals(emptyMap<String, List<Item>>(), state.latest)
    }
}
