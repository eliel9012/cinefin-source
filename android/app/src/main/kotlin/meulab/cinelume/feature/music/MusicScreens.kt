package meulab.cinelume.feature.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.ui.components.*
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

/** Status bar, cutout and, when nothing sits below, the navigation bar. */
@Composable
internal fun Modifier.screenInsets() = windowInsetsPadding(
    WindowInsets.safeDrawing.only(
        if (metrics().compact) WindowInsetsSides.Horizontal + WindowInsetsSides.Vertical
        // The rail already covers the start edge.
        else WindowInsetsSides.End + WindowInsetsSides.Vertical,
    ),
)

@Composable
fun MusicScreen(nav: NavController) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = viewModel(key = "${api.session.server}|${api.session.userId}|music") { MusicViewModel(app, api) }
    val m = metrics()
    Column(Modifier.fillMaxSize().screenInsets()) {
        val libraries = model.libraries
        Row(Modifier.fillMaxWidth().padding(horizontal = m.page, vertical = Space.sm), Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.common_music), Modifier.padding(end = Space.sm).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1,
            )
            // The title keeps its line; the button takes what is left.
            if (libraries is Load.Ready && libraries.value.isNotEmpty()) {
                FilledTonalButton(
                    { model.shuffleAll() }, Modifier.weight(1f, fill = false), enabled = !model.shuffling,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Shuffle, null)
                    Spacer(Modifier.width(Space.sm))
                    Text(
                        stringResource(R.string.music_shuffle_all), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(10.sp, 14.sp, 0.5.sp),
                    )
                }
            }
        }
        model.shuffleError?.let { Text(errorText(it), Modifier.padding(horizontal = m.page), color = MaterialTheme.colorScheme.error) }
        when {
            libraries is Load.Busy -> BusyBox()
            libraries is Load.Failed -> ErrorBox(libraries.error, model::reload)
            libraries is Load.Ready && libraries.value.isEmpty() -> MessageBox(stringResource(R.string.music_no_library))
            libraries is Load.Ready -> {
                if (libraries.value.size > 1) {
                    LazyRow(contentPadding = PaddingValues(horizontal = m.page), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        item { FilterChip(model.library == null, { model.choose(null) }, { Text(stringResource(R.string.music_all_libraries)) }) }
                        items(libraries.value, key = { it.id }) { FilterChip(model.library == it.id, { model.choose(it.id) }, { Text(it.name) }) }
                    }
                }
                PrimaryScrollableTabRow(model.tab.ordinal, containerColor = Color.Transparent, edgePadding = m.page) {
                    MusicTab.entries.forEach { tab ->
                        val label = when (tab) {
                            MusicTab.Artists -> R.string.music_artists
                            MusicTab.Albums -> R.string.music_albums
                            MusicTab.Songs -> R.string.music_songs
                            MusicTab.Playlists -> R.string.music_playlists
                        }
                        Tab(model.tab == tab, { model.tab = tab }, text = { Text(stringResource(label), maxLines = 1) })
                    }
                }
                val saved = rememberSaveableStateHolder()
                saved.SaveableStateProvider("${model.tab}|${model.library}") { MusicList(nav, model) }
            }
        }
    }
}

@Composable
private fun MusicList(nav: NavController, model: MusicViewModel) {
    val app = LocalApp.current
    val m = metrics()
    val tab = model.tab
    val pager = remember(tab, model.library) { model.pager(tab) }
    val page by pager.state.collectAsStateWithLifecycle()
    val error = page.error
    if (page.items.isEmpty()) {
        when {
            error != null -> ErrorBox(error, pager::retry)
            page.complete -> MessageBox(stringResource(R.string.music_empty))
            else -> BusyBox()
        }
        return
    }
    val footer: @Composable () -> Unit = {
        if (error != null) ErrorBox(error, pager::retry, Modifier.fillMaxWidth())
        else if (page.loading) BusyBox(Modifier.fillMaxWidth().padding(Space.lg))
    }
    // Asks for the next page shortly before the end comes into view.
    @Composable
    fun NearEnd(index: Int) {
        if (index >= page.items.size - 12) LaunchedEffect(page.items.size) { pager.more() }
    }
    if (tab == MusicTab.Songs) {
        val playing by app.music.state.collectAsStateWithLifecycle()
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = Space.lg)) {
            itemsIndexed(page.items) { index, song ->
                NearEnd(index)
                SongRow(song, app, { app.music.play(page.items, index) }, current = playing.current?.id == song.id)
            }
            item { footer() }
        }
    } else {
        LazyVerticalGrid(
            GridCells.Adaptive(m.gridMin), Modifier.fillMaxSize(), rememberLazyGridState(),
            contentPadding = PaddingValues(start = m.page, end = m.page, top = Space.md, bottom = Space.xl),
            horizontalArrangement = Arrangement.spacedBy(m.gutter), verticalArrangement = Arrangement.spacedBy(m.gutter),
        ) {
            if (tab == MusicTab.Albums && model.recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionTitle(stringResource(R.string.music_recently_added), Modifier.padding(bottom = Space.sm))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
                            items(model.recent, key = { it.id }) { MediaCard(it, { nav.open(it) }, Modifier.width(m.posterWidth)) }
                        }
                        SectionTitle(stringResource(R.string.music_albums), Modifier.padding(top = Space.lg))
                    }
                }
            }
            gridItemsIndexed(page.items) { index, item ->
                NearEnd(index)
                MediaCard(item, { nav.open(item) }, Modifier.fillMaxWidth())
            }
            item(span = { GridItemSpan(maxLineSpan) }) { footer() }
        }
    }
}
