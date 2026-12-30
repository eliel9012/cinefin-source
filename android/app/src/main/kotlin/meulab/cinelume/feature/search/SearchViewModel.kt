package meulab.cinelume.feature.search

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.feature.library.attempt

internal class SearchViewModel : ViewModel() {
    /** Compose state, not a flow: a text field fed by a flow can drop letters typed quickly. */
    var text by mutableStateOf("")
        private set
    private val _state = MutableStateFlow<SearchState>(SearchState.Idle)
    val state = _state.asStateFlow()
    private val _recent = MutableStateFlow(emptyList<String>())
    val recent = _recent.asStateFlow()
    private var job: Job? = null
    private var app: AppContainer? = null
    private var owner: JellyfinApi? = null

    fun start(app: AppContainer, api: JellyfinApi) {
        if (owner === api) return
        this.app = app
        owner = api
        job?.cancel()
        text = ""
        _state.value = SearchState.Idle
        _recent.value = prefs()?.getString(key(api), null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
    }

    fun type(value: String) {
        val changed = value.trim() != text.trim()
        text = value
        if (changed) search(debounce = true)
    }

    /** Keyboard search action or a recent term: no waiting. */
    fun submit(value: String = text) {
        text = value
        remember()
        search(debounce = false)
    }

    /** A term worth keeping: it was submitted or one of its results was opened. */
    fun remember() = save(addRecent(_recent.value, text))

    fun clearRecent() = save(emptyList())

    fun retry() = search(debounce = false)

    /** Watched state or favourites changed: update the results without blanking them. */
    fun refresh() = search(debounce = false, silent = true)

    private fun search(debounce: Boolean, silent: Boolean = false) {
        val app = app ?: return
        val api = owner ?: return
        job?.cancel()
        val term = text.trim()
        if (term.isEmpty()) {
            _state.value = SearchState.Idle
            return
        }
        job = viewModelScope.launch {
            if (debounce) delay(300)
            if (!silent) _state.value = SearchState.Busy
            val results = coroutineScope {
                SearchSection.entries.map { section ->
                    async { section to attempt(app, api) { api.search(term, section.type) } }
                }.awaitAll()
            }
            _state.value = SearchState.of(term, results)
        }
    }

    private fun save(list: List<String>) {
        val api = owner ?: return
        _recent.value = list
        prefs()?.edit()?.putString(key(api), list.joinToString("\n"))?.apply()
    }

    private fun prefs() = app?.context?.getSharedPreferences("recent_searches", Context.MODE_PRIVATE)

    // Per server and person, so another account on this device never sees them.
    private fun key(api: JellyfinApi) = "${api.session.server}|${api.session.userId}"
}
