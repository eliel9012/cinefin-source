package meulab.cinelume.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.Item
import meulab.cinelume.ui.components.BusyBox
import meulab.cinelume.ui.components.ErrorBox
import meulab.cinelume.ui.components.MediaCard
import meulab.cinelume.ui.components.MessageBox
import meulab.cinelume.ui.shell.LibraryRoute
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

@Composable
fun LibraryScreen(nav: NavController, route: LibraryRoute) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = viewModel<LibraryViewModel>()
    LaunchedEffect(api, route) { model.start(app, api, route.id, route.collectionType) }
    val revision by app.libraryRevision.collectAsStateWithLifecycle()
    val state = model.state.collectAsStateWithLifecycle().value ?: return
    LaunchedEffect(revision) { model.sync(revision) }

    val query = state.query
    val paged = state.paged
    val grid = rememberLazyGridState()
    // A new query starts at the top; rotation and returning keep the position.
    var shown by rememberSaveable { mutableIntStateOf(query.hashCode()) }
    LaunchedEffect(query) {
        if (shown != query.hashCode()) {
            shown = query.hashCode()
            grid.scrollToItem(0)
        }
    }
    val latest by rememberUpdatedState(paged)
    LaunchedEffect(grid) {
        snapshotFlow {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            // The offset, not a flag: every new page near the end asks again.
            latest.next.takeIf { latest.canLoadMore && last >= grid.layoutInfo.totalItemsCount - PAGE_SIZE / 3 }
        }.collect { if (it != null) model.loadMore() }
    }

    var menu by remember { mutableStateOf<Item?>(null) }
    val m = metrics()
    val menuLabel = stringResource(R.string.library_options)

    Column(Modifier.fillMaxSize().pageInsets().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
            }
            Text(
                route.title, Modifier.weight(1f).padding(horizontal = Space.sm).semantics { heading() },
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val byName = query.sort == SortField.Name
            // The side strip needs height for 27 letters; short windows get a menu instead.
            val strip = byName && maxHeight >= 16.dp * 27
            Row(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(m.gridMin),
                    state = grid,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(start = m.page, end = if (strip) Space.xs else m.page, bottom = Space.xl),
                    horizontalArrangement = Arrangement.spacedBy(m.gutter),
                    verticalArrangement = Arrangement.spacedBy(m.gutter),
                ) {
                    item(key = "controls", span = { GridItemSpan(maxLineSpan) }) {
                        Controls(state, letterMenu = byName && !strip, onChange = model::change)
                    }
                    val error = paged.error
                    if (paged.items.isEmpty()) {
                        item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                            val box = Modifier.fillMaxWidth().padding(top = Space.xxxl)
                            when {
                                error != null -> ErrorBox(error, model::loadMore, box)
                                !paged.loaded || paged.loading -> BusyBox(box)
                                else -> MessageBox(stringResource(R.string.library_empty), box)
                            }
                        }
                    } else {
                        items(paged.items, key = { it.id }) { item ->
                            MediaCard(
                                item, { nav.open(item) },
                                onLongClick = { menu = item }, onLongClickLabel = menuLabel,
                            )
                        }
                        if (error != null) item(key = "more-error", span = { GridItemSpan(maxLineSpan) }) {
                            ErrorBox(error, model::loadMore, Modifier.fillMaxWidth())
                        } else if (paged.loading) item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                            BusyBox(Modifier.fillMaxWidth().padding(Space.lg))
                        }
                    }
                }
                if (strip) LetterStrip(query.letter) { model.change(query.copy(letter = it)) }
            }
        }
    }
    menu?.let { ItemMenu(it) { menu = null } }
}

@Composable
private fun Controls(state: LibraryState, letterMenu: Boolean, onChange: (LibraryQuery) -> Unit) {
    val query = state.query
    val paged = state.paged
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            SortChip(query, onChange)
            MenuChip(stringResource(watchedLabel(query.watched)), query.watched != Watched.All) { close ->
                Watched.entries.forEach { value ->
                    Choice(stringResource(watchedLabel(value)), value == query.watched) { close(); onChange(query.copy(watched = value)) }
                }
            }
            FilterChip(
                selected = query.favorites,
                onClick = { onChange(query.copy(favorites = !query.favorites)) },
                label = { Text(stringResource(R.string.library_filter_favorites)) },
                leadingIcon = if (query.favorites) ({ Icon(Icons.Rounded.Check, null) }) else null,
            )
            if (state.genres.isNotEmpty()) {
                MenuChip(query.genre ?: stringResource(R.string.library_genre), query.genre != null) { close ->
                    Choice(stringResource(R.string.library_genre_all), query.genre == null) { close(); onChange(query.copy(genre = null)) }
                    state.genres.forEach { genre ->
                        Choice(genre, genre == query.genre) { close(); onChange(query.copy(genre = genre)) }
                    }
                }
            }
            if (letterMenu) {
                MenuChip(query.letter ?: stringResource(R.string.library_letters), query.letter != null) { close ->
                    Choice(stringResource(R.string.library_filter_all), query.letter == null) { close(); onChange(query.copy(letter = null)) }
                    LETTERS.forEach { letter ->
                        Choice(letter, letter == query.letter) { close(); onChange(query.copy(letter = letter)) }
                    }
                }
            }
        }
        if (paged.loaded) {
            Text(
                pluralStringResource(R.plurals.library_count, paged.total, paged.total),
                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SortChip(query: LibraryQuery, onChange: (LibraryQuery) -> Unit) {
    MenuChip(stringResource(query.sort?.let(::sortLabel) ?: R.string.library_sort), false) { close ->
        if (query.collectionType == "BoxSet") {
            Choice(stringResource(R.string.library_sort_default), query.sort == null) {
                close(); onChange(query.copy(sort = null, letter = null))
            }
        }
        SortField.entries.forEach { field ->
            Choice(stringResource(sortLabel(field)), field == query.sort) { close(); onChange(query.sortedBy(field)) }
        }
        if (query.sort != null) {
            HorizontalDivider()
            Choice(stringResource(R.string.library_ascending), !query.descending) { close(); onChange(query.copy(descending = false)) }
            Choice(stringResource(R.string.library_descending), query.descending) { close(); onChange(query.copy(descending = true)) }
        }
    }
}

@Composable
private fun MenuChip(label: String, selected: Boolean, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected, onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, null) },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) { content { open = false } }
    }
}

@Composable
private fun Choice(label: String, chosen: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(label) }, onClick = onClick,
    trailingIcon = if (chosen) ({ Icon(Icons.Rounded.Check, null) }) else null,
    modifier = Modifier.semantics { this.selected = chosen },
)

/** Tap or drag to show only the titles under a letter; tapping the chosen one again shows everything. */
@Composable
private fun LetterStrip(chosen: String?, onChoose: (String?) -> Unit) {
    val choose by rememberUpdatedState(onChoose)
    var dragged by remember { mutableStateOf<String?>(null) }
    Column(
        Modifier.width(32.dp).fillMaxHeight().padding(vertical = Space.xs).pointerInput(Unit) {
            fun at(y: Float) = LETTERS[(y / size.height * LETTERS.size).toInt().coerceIn(0, LETTERS.lastIndex)]
            detectVerticalDragGestures(
                onDragStart = { dragged = at(it.y) },
                // Ask the server once, when the finger lifts.
                onDragEnd = { dragged?.let { choose(it) }; dragged = null },
                onDragCancel = { dragged = null },
            ) { change, _ -> change.consume(); dragged = at(change.position.y) }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val active = dragged ?: chosen
        LETTERS.forEach { letter ->
            val label = stringResource(R.string.library_letter, letter)
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .clickable(role = Role.Button) { choose(letter.takeIf { it != chosen }) }
                    .semantics { contentDescription = label; selected = letter == chosen },
                Alignment.Center,
            ) {
                Text(
                    letter, fontSize = 11.sp, lineHeight = 11.sp,
                    fontWeight = if (letter == active) FontWeight.Black else FontWeight.Normal,
                    color = if (letter == active) Brand.Amber else Brand.Muted,
                )
            }
        }
    }
}

private fun sortLabel(field: SortField) = when (field) {
    SortField.Name -> R.string.library_sort_name
    SortField.Added -> R.string.library_sort_added
    SortField.Release -> R.string.library_sort_release
    SortField.Rating -> R.string.library_sort_rating
}

private fun watchedLabel(value: Watched) = when (value) {
    Watched.All -> R.string.library_filter_all
    Watched.Watched -> R.string.library_filter_watched
    Watched.Unwatched -> R.string.library_filter_unwatched
}
