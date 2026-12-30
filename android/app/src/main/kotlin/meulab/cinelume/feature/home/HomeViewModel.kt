package meulab.cinelume.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.feature.library.attempt

internal class HomeViewModel : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state = _state.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    /** Only for the pull gesture; background reloads are silent. */
    val refreshing = _refreshing.asStateFlow()
    private var job: Job? = null
    private var owner: JellyfinApi? = null

    fun load(app: AppContainer, api: JellyfinApi, pulled: Boolean = false) {
        if (owner !== api) {
            owner = api
            _state.value = HomeState()
        }
        job?.cancel()
        if (pulled) _refreshing.value = true
        job = viewModelScope.launch {
            _state.update { it.started() }
            val hidden = app.settings.flow.first().hiddenLibraries
            coroutineScope {
                launch {
                    val result = attempt(app, api) { api.resume() }
                    _state.update { it.resume(result) }
                }
                launch {
                    val result = attempt(app, api) { api.nextUp() }
                    _state.update { it.nextUp(result) }
                }
                launch {
                    val result = attempt(app, api) { api.libraries() }
                    _state.update { it.libraries(result, hidden) }
                    _state.value.libraries.forEach { library ->
                        launch {
                            val latest = attempt(app, api) { api.latest(library.id) }
                            _state.update { it.latest(library.id, latest) }
                        }
                    }
                }
            }
            _state.update { it.finished() }
            _refreshing.value = false
        }
    }
}
