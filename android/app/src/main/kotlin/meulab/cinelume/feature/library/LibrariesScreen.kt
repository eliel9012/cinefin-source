package meulab.cinelume.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.ui.components.Artwork
import meulab.cinelume.ui.components.BusyBox
import meulab.cinelume.ui.components.ErrorBox
import meulab.cinelume.ui.components.Load
import meulab.cinelume.ui.components.MessageBox
import meulab.cinelume.ui.components.posterUrl
import meulab.cinelume.ui.components.wideUrl
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Radius
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

internal class LibrariesViewModel : ViewModel() {
    private val _state = MutableStateFlow<Load<List<Item>>>(Load.Busy)
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var owner: JellyfinApi? = null

    fun load(app: AppContainer, api: JellyfinApi) {
        if (owner !== api) {
            owner = api
            _state.value = Load.Busy
        }
        job?.cancel()
        if (_state.value is Load.Failed) _state.value = Load.Busy
        job = viewModelScope.launch {
            attempt(app, api) { api.libraries() }.fold(
                { _state.value = Load.Ready(it) },
                // A failed refresh keeps the list already on screen.
                { if (_state.value !is Load.Ready) _state.value = Load.Failed(it) },
            )
        }
    }
}

@Composable
fun LibrariesScreen(nav: NavController) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = viewModel<LibrariesViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val settings by app.currentSettings.collectAsStateWithLifecycle()
    LifecycleResumeEffect(api) {
        model.load(app, api)
        onPauseOrDispose {}
    }
    val m = metrics()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (m.compact) m.wideWidth * 0.8f else m.wideWidth),
        modifier = Modifier.fillMaxSize().pageInsets().statusBarsPadding(),
        contentPadding = PaddingValues(m.page),
        horizontalArrangement = Arrangement.spacedBy(m.gutter),
        verticalArrangement = Arrangement.spacedBy(m.gutter),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.common_libraries), Modifier.padding(vertical = Space.sm).semantics { heading() },
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
            )
        }
        val full: (@Composable () -> Unit)? = when (val load = state) {
            Load.Busy -> ({ BusyBox(Modifier.fillMaxWidth().aspectRatio(1f)) })
            is Load.Failed -> ({ ErrorBox(load.error, { model.load(app, api) }, Modifier.fillMaxWidth()) })
            is Load.Ready ->
                if (load.value.any { it.id !in settings.hiddenLibraries }) null
                else ({ MessageBox(stringResource(R.string.library_none), Modifier.fillMaxWidth()) })
        }
        if (full != null) item(key = "status", span = { GridItemSpan(maxLineSpan) }) { full() }
        else items((state as Load.Ready).value.filter { it.id !in settings.hiddenLibraries }, key = { it.id }) { library ->
            Column(Modifier.clip(RoundedCornerShape(Radius.poster)).clickable(role = Role.Button) { nav.open(library) }) {
                val art = if (library.imageTags["Primary"] != null) posterUrl(api, library, 640) else wideUrl(api, library, 640)
                Artwork(art, library.type, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Text(
                    library.name, Modifier.padding(vertical = Space.sm), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
