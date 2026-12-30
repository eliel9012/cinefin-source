package meulab.cinelume.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.feature.library.ItemMenu
import meulab.cinelume.feature.library.Shelf
import meulab.cinelume.feature.library.pageInsets
import meulab.cinelume.ui.components.BusyBox
import meulab.cinelume.ui.components.ErrorBox
import meulab.cinelume.ui.components.MessageBox
import meulab.cinelume.ui.shell.OfflineRoute
import meulab.cinelume.ui.shell.SettingsRoute
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavController) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = viewModel<HomeViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val refreshing by model.refreshing.collectAsStateWithLifecycle()
    val revision by app.libraryRevision.collectAsStateWithLifecycle()
    val settings by app.currentSettings.collectAsStateWithLifecycle()
    // Also runs when coming back from the player or a detail screen.
    LifecycleResumeEffect(api, revision, settings.hiddenLibraries) {
        model.load(app, api)
        onPauseOrDispose {}
    }
    val downloads by app.downloads.entries.collectAsStateWithLifecycle()
    val hasDownloads = downloads.any { it.status == DownloadStatus.Done }
    var menu by remember { mutableStateOf<Item?>(null) }
    val m = metrics()
    val open: (Item) -> Unit = { nav.open(it) }
    val showMenu: (Item) -> Unit = { menu = it }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { model.load(app, api, pulled = true) },
        modifier = Modifier.fillMaxSize().pageInsets(),
    ) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            item(key = "title") {
                Column {
                    // Tablets reach Settings from the side rail.
                    if (m.compact) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = m.page, vertical = Space.sm), Arrangement.End) {
                            FilledTonalIconButton(onClick = { nav.navigate(SettingsRoute) { launchSingleTop = true } }) {
                                Icon(Icons.Rounded.Settings, stringResource(R.string.common_settings))
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.common_home),
                        Modifier.padding(horizontal = m.page, vertical = if (m.compact) 0.dp else Space.lg).semantics { heading() },
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
                    )
                }
            }
            val error = state.error
            when {
                state.isEmpty && !state.loaded -> item(key = "busy") { BusyBox(Modifier.fillParentMaxSize(0.7f)) }
                state.isEmpty && error != null -> item(key = "error") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        ErrorBox(error, { model.load(app, api) }, Modifier.fillMaxWidth().padding(top = Space.xxxl))
                        if (hasDownloads) TextButton(onClick = {
                            nav.navigate(OfflineRoute) {
                                popUpTo(nav.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }) { Text(stringResource(R.string.home_open_offline)) }
                    }
                }
                state.isEmpty -> item(key = "empty") {
                    MessageBox(stringResource(R.string.home_nothing), Modifier.fillParentMaxSize(0.7f))
                }
                else -> {
                    if (error != null && state.loaded) item(key = "partial") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = m.page), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.home_partial), Modifier.weight(1f), color = Brand.Muted)
                            TextButton(onClick = { model.load(app, api) }) { Text(stringResource(R.string.common_retry)) }
                        }
                    }
                    if (state.resume.isNotEmpty()) item(key = "resume") {
                        Shelf(
                            stringResource(R.string.home_continue_watching), state.resume, open, showMenu,
                            wide = { it.type == "Episode" }, overview = true,
                        )
                    }
                    if (state.nextUp.isNotEmpty()) item(key = "next") {
                        Shelf(stringResource(R.string.home_next_up), state.nextUp, open, showMenu, wide = { true }, overview = true)
                    }
                    items(state.libraries, key = { "latest-" + it.id }) { library ->
                        Shelf(
                            stringResource(R.string.home_recently_added, library.name),
                            state.latest[library.id].orEmpty(), open, showMenu,
                        )
                    }
                }
            }
        }
    }
    menu?.let { ItemMenu(it) { menu = null } }
}
