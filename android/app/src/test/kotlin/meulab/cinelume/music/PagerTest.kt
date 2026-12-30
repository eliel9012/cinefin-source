package meulab.cinelume.music

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import meulab.cinelume.core.Item
import meulab.cinelume.core.ItemsPage
import meulab.cinelume.feature.music.Pager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PagerTest {
    @Test
    fun loadsUntilTheTotalAndWaitsForRetryAfterAnError() = runTest(UnconfinedTestDispatcher()) {
        var fail = true
        val starts = mutableListOf<Int>()
        val pager = Pager(this, pageSize = 2) { start, limit ->
            starts += start
            if (start == 2 && fail) throw IOException("down")
            ItemsPage(List(minOf(limit, 3 - start)) { Item("${start + it}") }, total = 3)
        }
        pager.more()
        pager.more()
        assertNotNull(pager.state.value.error)
        pager.more() // ignored until retry
        fail = false
        pager.retry()
        assertNull(pager.state.value.error)
        assertTrue(pager.state.value.complete)
        assertEquals(listOf("0", "1", "2"), pager.state.value.items.map { it.id })
        pager.more()
        assertEquals(listOf(0, 2, 2), starts)
    }
}
