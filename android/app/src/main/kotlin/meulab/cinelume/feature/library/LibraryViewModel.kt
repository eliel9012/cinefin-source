package meulab.cinelume.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.JellyfinApi

internal data class LibraryState(val query: LibraryQuery, val paged: Paged = Paged(), val genres: List<String> = emptyList())

/** One grid. Every change of query cancels the request in flight, so pages of two queries never mix. */
internal class LibraryViewModel : ViewModel() {
    private val _state = MutableStateFlow<LibraryState?>(null)
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var owner: JellyfinApi? = null
    private var app: AppContainer? = null
    private var revision = 0

    fun start(app: AppContainer, api: JellyfinApi, parentId: String, collectionType: String?) {
        if (owner === api) return
        owner = api
        this.app = app
        revision = app.libraryRevision.value
        _state.value = LibraryState(LibraryQuery(parentId, collectionType))
        viewModelScope.launch {
            attempt(app, api) { api.genres(parentId) }
                .onSuccess { found -> _state.update { it?.copy(genres = found.map { genre -> genre.name }) } }
        }
        reload()
    }

    fun change(query: LibraryQuery) {
        if (query == _state.value?.query) return
        _state.update { it?.copy(query = query, paged = Paged()) }
        reload()
    }

    /** Also the retry action: a failed later page is asked again without losing the earlier ones. */
    fun loadMore() {
        val paged = _state.value?.paged ?: return
        if (paged.loading) return
        if (!paged.loaded) reload() else if (paged.next < paged.total) fetch(start = paged.next, limit = PAGE_SIZE, replace = false)
    }

    /** Watched state or favourites changed: reload what is on screen, keeping the scroll position. */
    fun sync(newRevision: Int) {
        if (newRevision == revision) return
        revision = newRevision
        val paged = _state.value?.paged ?: return
        fetch(start = 0, limit = maxOf(paged.next, PAGE_SIZE), replace = true)
    }

    fun reload() = fetch(start = 0, limit = PAGE_SIZE, replace = true)

    private fun fetch(start: Int, limit: Int, replace: Boolean) {
        val app = app ?: return
        val api = owner ?: return
        val query = _state.value?.query ?: return
        job?.cancel()
        _state.update { it?.copy(paged = it.paged.requested()) }
        job = viewModelScope.launch {
            val result = attempt(app, api) { api.items(*query.params(start, limit)) }
            _state.update { state ->
                state?.copy(
                    paged = result.fold(
                        { if (replace) state.paged.replaced(it) else state.paged.appended(it) },
                        state.paged::failed,
                    ),
                )
            }
        }
    }
}
