package meulab.cinelume.feature.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.ui.components.*
import meulab.cinelume.ui.shell.ArtistRoute
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Radius
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

private data class Collection(val item: Item, val songs: List<Item>)

@Composable
fun AlbumScreen(nav: NavController, id: String) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = loadViewModel(app, api, "album/$id") {
        Collection(
            item(id),
            items("parentId" to id, "includeItemTypes" to "Audio", "sortBy" to "ParentIndexNumber,IndexNumber,SortName").items,
        )
    }
    Loaded(nav, model) { album -> Tracks(nav, app, album, isAlbum = true) }
}

@Composable
fun PlaylistScreen(nav: NavController, id: String) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = loadViewModel(app, api, "playlist/$id") {
        Collection(item(id), playlistItems(id).filter { it.type == "Audio" })
    }
    Loaded(nav, model) { playlist -> Tracks(nav, app, playlist, isAlbum = false) }
}

/** Back button above whatever state the request is in. */
@Composable
private fun <T> Loaded(nav: NavController, model: LoadViewModel<T>, content: @Composable (T) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().screenInsets()) {
        IconButton({ nav.popBackStack() }, Modifier.padding(start = Space.xs)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
        }
        when (val load = state) {
            Load.Busy -> BusyBox()
            is Load.Failed -> ErrorBox(load.error, model::reload)
            is Load.Ready -> content(load.value)
        }
    }
}

@Composable
private fun Tracks(nav: NavController, app: AppContainer, data: Collection, isAlbum: Boolean) {
    val (item, songs) = data
    val playing by app.music.state.collectAsStateWithLifecycle()
    val downloads = remember { runCatching { app.downloads }.getOrNull() }
    val entries = downloads?.entries?.collectAsStateWithLifecycle()?.value.orEmpty()
    val status = remember(entries) { entries.associate { it.item.id to it.status } }
    val color = rememberArtColor(artOf(app, item, 600))

    val header: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(metrics().page), horizontalAlignment = Alignment.CenterHorizontally) {
            Artwork(artOf(app, item, 600), item.type, Modifier.widthIn(max = 280.dp).fillMaxWidth(0.7f).aspectRatio(1f), Radius.card)
            Spacer(Modifier.height(Space.lg))
            Text(item.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            val artist = item.albumArtists.firstOrNull { it.id != null }
            if (artist?.id != null) {
                TextButton({ nav.navigate(ArtistRoute(artist.id)) }) { Text(artist.name) }
            } else {
                item.albumArtist?.let { Text(it, color = Brand.Muted) }
            }
            val minutes = (songs.sumOf { it.runtimeMs } / 60_000).toInt()
            Text(
                listOfNotNull(
                    item.year?.toString(),
                    pluralStringResource(R.plurals.music_song_count, songs.size, songs.size),
                    if (minutes > 0) stringResource(R.string.common_minutes, minutes) else null,
                ).joinToString(" · "),
                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(Space.md))
            PlayShuffleButtons(
                { app.music.play(songs, 0) }, { app.music.play(songs, -1, shuffle = true) },
                songs.isNotEmpty(), Modifier.widthIn(max = 420.dp).fillMaxWidth(),
            )
            if (isAlbum && downloads != null && songs.isNotEmpty()) {
                val done = songs.all { status[it.id] == DownloadStatus.Done }
                // The album itself is listed only until the downloads turn it into its songs.
                val busy = (songs + item).any { status[it.id] == DownloadStatus.Queued || status[it.id] == DownloadStatus.Running }
                TextButton(
                    // Skips what is already there and queues failed songs again.
                    { downloads.enqueue(item) },
                    Modifier.heightIn(min = 48.dp), enabled = !done && !busy,
                ) {
                    Icon(if (done) Icons.Rounded.DownloadDone else Icons.Rounded.Download, null)
                    Spacer(Modifier.width(Space.sm))
                    Text(
                        stringResource(
                            if (done) R.string.music_downloaded else if (busy) R.string.music_downloading else R.string.music_download_album,
                        ),
                    )
                }
            }
            item.overview?.takeIf { it.isNotBlank() }?.let { Biography(it) }
        }
    }

    val rows: LazyListScope.() -> Unit = {
        if (songs.isEmpty()) item { MessageBox(stringResource(R.string.music_empty), Modifier.fillMaxWidth()) }
        val groups = if (isAlbum) discs(songs) else listOf(null to songs)
        val order = groups.flatMap { it.second }
        var offset = 0
        groups.forEach { (number, tracks) ->
            if (number != null) item {
                Text(
                    stringResource(R.string.music_disc, number),
                    Modifier.padding(horizontal = Space.lg, vertical = Space.sm).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall, color = Brand.Amber,
                )
            }
            val start = offset
            itemsIndexed(tracks) { i, song ->
                SongRow(
                    song, app, { app.music.play(order, start + i) },
                    number = if (isAlbum) song.index ?: (i + 1) else null,
                    current = playing.current?.id == song.id,
                    downloaded = status[song.id] == DownloadStatus.Done,
                )
            }
            offset += tracks.size
        }
    }

    if (LocalConfiguration.current.screenWidthDp >= 840) {
        Row(Modifier.fillMaxSize().wash(color)) {
            Column(Modifier.weight(0.42f).fillMaxHeight().verticalScroll(rememberScrollState())) { header() }
            LazyColumn(Modifier.weight(0.58f).fillMaxHeight(), contentPadding = PaddingValues(bottom = Space.xl)) { rows() }
        }
    } else {
        LazyColumn(Modifier.fillMaxSize().wash(color), contentPadding = PaddingValues(bottom = Space.xl)) {
            item { header() }
            rows()
        }
    }
}

/** A long text, folded until tapped. */
@Composable
private fun Biography(text: String) {
    var open by remember { mutableStateOf(false) }
    Text(
        text, Modifier.padding(top = Space.md).widthIn(max = 640.dp).clickable { open = !open },
        maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodyMedium, color = Brand.Muted,
    )
}

private data class Artist(val item: Item, val albums: List<Item>, val top: List<Item>, val songs: List<Item>)

@Composable
fun ArtistScreen(nav: NavController, id: String) {
    val app = LocalApp.current
    val api = app.api ?: return
    val model = loadViewModel(app, api, "artist/$id") {
        Artist(
            item(id),
            items(
                "albumArtistIds" to id, "includeItemTypes" to "MusicAlbum", "recursive" to true,
                "sortBy" to "ProductionYear,SortName", "sortOrder" to "Descending",
            ).items,
            items(
                "artistIds" to id, "includeItemTypes" to "Audio", "recursive" to true, "filters" to "IsPlayed",
                "sortBy" to "PlayCount", "sortOrder" to "Descending", "limit" to 5,
            ).items,
            items(
                "artistIds" to id, "includeItemTypes" to "Audio", "recursive" to true,
                "sortBy" to "Album,ParentIndexNumber,IndexNumber", "limit" to 500,
            ).items,
        )
    }
    Loaded(nav, model) { artist ->
        val m = metrics()
        val playing by app.music.state.collectAsStateWithLifecycle()
        val color = rememberArtColor(artOf(app, artist.item, 600))
        LazyVerticalGrid(
            GridCells.Adaptive(m.gridMin), Modifier.fillMaxSize().wash(color),
            contentPadding = PaddingValues(start = m.page, end = m.page, bottom = Space.xl),
            horizontalArrangement = Arrangement.spacedBy(m.gutter), verticalArrangement = Arrangement.spacedBy(m.gutter),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(artOf(app, artist.item, 600), "MusicArtist", Modifier.size(if (m.compact) 180.dp else 240.dp), 120.dp)
                    Spacer(Modifier.height(Space.md))
                    Text(artist.item.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(Space.md))
                    PlayShuffleButtons(
                        { app.music.play(artist.songs, 0) }, { app.music.play(artist.songs, -1, shuffle = true) },
                        artist.songs.isNotEmpty(), Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                    )
                    artist.item.overview?.takeIf { it.isNotBlank() }?.let { Biography(it) }
                }
            }
            if (artist.top.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionTitle(stringResource(R.string.music_top_songs))
                        artist.top.forEachIndexed { i, song ->
                            SongRow(song, app, { app.music.play(artist.top, i) }, current = playing.current?.id == song.id)
                        }
                    }
                }
            }
            if (artist.albums.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(stringResource(R.string.music_albums)) }
                items(artist.albums, key = { it.id }) { MediaCard(it, { nav.open(it) }, Modifier.fillMaxWidth()) }
            }
        }
    }
}
