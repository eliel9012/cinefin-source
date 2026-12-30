package meulab.cinelume.feature.music

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import meulab.cinelume.core.Item
import meulab.cinelume.core.ItemsPage

data class Paged(
    val items: List<Item> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
    val complete: Boolean = false,
)

/** An endless list, one request at a time. [load] is asked again after an error only by [retry]. */
class Pager(
    private val scope: CoroutineScope,
    private val pageSize: Int = 60,
    private val load: suspend (start: Int, limit: Int) -> ItemsPage,
) {
    private val _state = MutableStateFlow(Paged())
    val state: StateFlow<Paged> = _state

    fun more() {
        val now = _state.value
        if (now.loading || now.complete || now.error != null) return
        _state.value = now.copy(loading = true)
        scope.launch {
            try {
                val page = load(now.items.size, pageSize)
                _state.update {
                    val items = it.items + page.items
                    Paged(items, complete = page.items.isEmpty() || (page.total > 0 && items.size >= page.total) || page.items.size < pageSize)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    fun retry() {
        _state.update { it.copy(error = null) }
        more()
    }
}
