package meulab.cinelume.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.Settings
import meulab.cinelume.ui.components.Load
import kotlin.coroutines.cancellation.CancellationException

class SettingsViewModel(private val app: AppContainer) : ViewModel() {
    private val _libraries = MutableStateFlow<Load<List<Item>>>(Load.Busy)
    val libraries: StateFlow<Load<List<Item>>> = _libraries.asStateFlow()
    private var job: Job? = null

    init { loadLibraries() }

    fun loadLibraries() {
        val api = app.api ?: return
        job?.cancel()
        _libraries.value = Load.Busy
        job = viewModelScope.launch {
            try {
                _libraries.value = Load.Ready(api.libraries())
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                app.sessionExpired(api)
            } catch (e: Exception) {
                _libraries.value = Load.Failed(e)
            }
        }
    }

    fun update(change: (Settings) -> Settings) {
        app.scope.launch { app.settings.update(change) }
    }

    fun setLibraryVisible(id: String, visible: Boolean) {
        app.scope.launch {
            app.settings.update { it.copy(hiddenLibraries = if (visible) it.hiddenLibraries - id else it.hiddenLibraries + id) }
            app.libraryChanged()
        }
    }

    /** Runs on the app scope: this screen disappears as soon as the session ends. */
    fun signOut() {
        app.scope.launch { app.signOut() }
    }
}
