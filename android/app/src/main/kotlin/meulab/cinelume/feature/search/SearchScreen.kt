package meulab.cinelume.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.Item
import meulab.cinelume.feature.library.ItemMenu
import meulab.cinelume.feature.library.Shelf
import meulab.cinelume.feature.library.pageInsets
import meulab.cinelume.ui.components.BusyBox
import meulab.cinelume.ui.components.ErrorBox
import meulab.cinelume.ui.components.MessageBox
import meulab.cinelume.ui.components.SectionTitle
import meulab.cinelume.ui.components.errorText
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

@Composable
fun SearchScreen(nav: NavController) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = viewModel<SearchViewModel>()
    LaunchedEffect(api) { model.start(app, api) }
    val text = model.text
    val state by model.state.collectAsStateWithLifecycle()
    val recent by model.recent.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf<Item?>(null) }
    val m = metrics()
    val keyboard = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    // Only the first time: coming back from a result should not pop the keyboard up again.
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focus.requestFocus()
            focused = true
        }
    }
    // Watched marks and favourites changed from the menu show on the cards.
    val revision by app.libraryRevision.collectAsStateWithLifecycle()
    var seen by rememberSaveable { mutableStateOf(revision) }
    LaunchedEffect(revision) {
        if (seen != revision) {
            seen = revision
            model.refresh()
        }
    }
    val open: (Item) -> Unit = { model.remember(); keyboard.clearFocus(); nav.open(it) }

    Column(Modifier.fillMaxSize().pageInsets().statusBarsPadding()) {
        OutlinedTextField(
            value = text,
            onValueChange = model::type,
            modifier = Modifier.fillMaxWidth().padding(horizontal = m.page, vertical = Space.sm).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.search_placeholder), maxLines = 1) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = if (text.isEmpty()) null else ({
                IconButton(onClick = { model.type(""); focus.requestFocus() }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.search_clear))
                }
            }),
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { model.submit(); keyboard.clearFocus() }),
        )
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = Space.xl),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            val box = Modifier.fillMaxWidth().padding(top = Space.xxxl)
            when (val current = state) {
                SearchState.Idle -> {
                    if (recent.isEmpty()) {
                        item(key = "hint") { MessageBox(stringResource(R.string.search_hint), box) }
                    } else {
                        item(key = "recent-title") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = m.page), verticalAlignment = Alignment.CenterVertically) {
                                SectionTitle(stringResource(R.string.search_recent), Modifier.weight(1f))
                                TextButton(onClick = model::clearRecent) { Text(stringResource(R.string.search_clear_recent)) }
                            }
                        }
                        items(recent, key = { "recent-$it" }) { term ->
                            ListItem(
                                headlineContent = { Text(term) },
                                leadingContent = { Icon(Icons.Rounded.History, null, tint = Brand.Muted) },
                                modifier = Modifier.clickable(role = Role.Button) { keyboard.clearFocus(); model.submit(term) },
                            )
                        }
                    }
                }
                SearchState.Busy -> item(key = "busy") { BusyBox(box) }
                is SearchState.Failed -> item(key = "error") { ErrorBox(current.error, model::retry, box) }
                is SearchState.Ready -> {
                    current.error?.let { error ->
                        item(key = "partial") {
                            Row(Modifier.fillMaxWidth().padding(horizontal = m.page), verticalAlignment = Alignment.CenterVertically) {
                                Text(errorText(error), Modifier.weight(1f), color = Brand.Muted)
                                TextButton(onClick = model::retry) { Text(stringResource(R.string.common_retry)) }
                            }
                        }
                    }
                    if (current.sections.isEmpty()) {
                        item(key = "none") { MessageBox(stringResource(R.string.search_none, current.term), box) }
                    }
                    items(current.sections.entries.toList(), key = { it.key.name }) { (section, found) ->
                        Shelf(
                            stringResource(label(section)), found, open, { menu = it },
                            wide = { section == SearchSection.Episodes },
                        )
                    }
                }
            }
        }
    }
    menu?.let { ItemMenu(it) { menu = null } }
}

private fun label(section: SearchSection) = when (section) {
    SearchSection.Movies -> R.string.search_movies
    SearchSection.Series -> R.string.search_series
    SearchSection.Episodes -> R.string.search_episodes
    SearchSection.Artists -> R.string.search_artists
    SearchSection.Albums -> R.string.search_albums
    SearchSection.Songs -> R.string.search_songs
}
