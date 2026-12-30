package meulab.cinelume.feature.offline

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.ui.components.Artwork
import meulab.cinelume.ui.components.MessageBox
import meulab.cinelume.ui.components.ProgressSliver
import meulab.cinelume.ui.components.episodeCode
import meulab.cinelume.ui.shell.PlayerRoute
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics
import java.io.File

data class OfflineState(
    val sections: OfflineSections = OfflineSections(),
    val used: Long = 0,
    val free: Long = 0,
    /** Ids ticked for deletion; empty means not selecting. */
    val selected: Set<String> = emptySet(),
    /** Ids waiting for the person to confirm deletion. */
    val confirming: Set<String> = emptySet(),
    val missing: Set<String> = emptySet(),
)

class OfflineViewModel(private val downloads: DownloadsImpl) : ViewModel() {
    private val selected = MutableStateFlow(emptySet<String>())
    private val confirming = MutableStateFlow(emptySet<String>())
    private val storage = flow {
        while (true) {
            emit(downloads.storage())
            delay(2_000)
        }
    }

    val state = combine(downloads.records, storage, selected, confirming) { records, (used, free), ticked, asking ->
        val ids = records.map { it.id }.toSet()
        OfflineState(
            offlineSections(records), used, free, ticked intersect ids, asking intersect ids,
            records.filter { it.entry.status == DownloadStatus.Done && downloads.localFile(it.id) == null }.map { it.id }.toSet(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OfflineState(offlineSections(downloads.records.value)))

    fun toggle(id: String) { selected.value = selected.value.let { if (id in it) it - id else it + id } }
    fun clearSelection() { selected.value = emptySet() }
    fun ask(ids: Set<String>) { confirming.value = ids }
    fun dismiss() { confirming.value = emptySet() }

    fun confirmDelete() {
        confirming.value.forEach(downloads::delete)
        confirming.value = emptySet()
        selected.value = emptySet()
    }

    fun cancel(id: String) = downloads.cancel(id)
    fun retry(id: String) = downloads.retry(id)
    fun artwork(id: String): File? = downloads.localArtwork(id)
}

@Composable
fun OfflineScreen(nav: NavController) {
    val app = LocalApp.current
    val vm = viewModel { OfflineViewModel(app.downloads as DownloadsImpl) }
    val state by vm.state.collectAsStateWithLifecycle()
    val m = metrics()
    val selecting = state.selected.isNotEmpty()
    BackHandler(selecting) { vm.clearSelection() }

    fun play(record: Record, queue: List<Record>) {
        when {
            record.id in state.missing -> Unit
            record.entry.item.type == "Audio" -> {
                val playable = queue.filterNot { it.id in state.missing }.map { it.entry.item }
                app.music.play(playable, playable.indexOfFirst { it.id == record.id }.coerceAtLeast(0))
            }
            else -> nav.navigate(PlayerRoute(record.id, offline = true))
        }
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Header(state, vm)
        if (state.sections.isEmpty) {
            MessageBox(stringResource(R.string.offline_empty))
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(if (m.compact) 320.dp else 360.dp),
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = m.page, end = m.page, bottom = Space.xl),
                horizontalArrangement = Arrangement.spacedBy(m.gutter),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                val s = state.sections
                if (s.inProgress.isNotEmpty()) {
                    title("progress") { stringResource(R.string.offline_in_progress) }
                    rows(s.inProgress, state, vm) { }
                }
                if (s.movies.isNotEmpty()) {
                    title("movies") { stringResource(R.string.offline_movies) }
                    rows(s.movies, state, vm) { play(it, s.movies) }
                }
                if (s.shows.isNotEmpty()) {
                    title("series") { stringResource(R.string.offline_series) }
                    s.shows.forEach { show ->
                        show.seasons.forEach { season ->
                            subtitle("season-${show.key}-${season.number}") {
                                listOfNotNull(show.name.ifEmpty { null }, season.name).joinToString(" · ")
                            }
                            rows(season.episodes, state, vm) { play(it, season.episodes) }
                        }
                    }
                }
                if (s.albums.isNotEmpty()) {
                    title("music") { stringResource(R.string.common_music) }
                    s.albums.forEach { album ->
                        subtitle("album-${album.key}") { listOfNotNull(album.name.ifEmpty { null }, album.artist).joinToString(" · ") }
                        rows(album.tracks, state, vm) { play(it, album.tracks) }
                    }
                }
            }
        }
    }

    if (state.confirming.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = vm::dismiss,
            title = { Text(pluralStringResource(R.plurals.offline_delete_title, state.confirming.size, state.confirming.size)) },
            text = { Text(stringResource(R.string.offline_delete_body)) },
            confirmButton = { TextButton(vm::confirmDelete) { Text(stringResource(R.string.offline_delete)) } },
            dismissButton = { TextButton(vm::dismiss) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun Header(state: OfflineState, vm: OfflineViewModel) {
    val context = LocalContext.current
    val page = metrics().page
    Row(
        Modifier.fillMaxWidth().padding(horizontal = page, vertical = Space.sm).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.selected.isEmpty()) {
            Column {
                Text(
                    stringResource(R.string.common_offline), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                )
                if (state.free > 0) {
                    Text(
                        stringResource(R.string.offline_storage, Formatter.formatShortFileSize(context, state.used), Formatter.formatShortFileSize(context, state.free)),
                        style = MaterialTheme.typography.bodySmall, color = Brand.Muted,
                    )
                }
            }
        } else {
            IconButton(vm::clearSelection) { Icon(Icons.Rounded.Close, stringResource(R.string.common_close)) }
            Text(
                pluralStringResource(R.plurals.offline_selected, state.selected.size, state.selected.size),
                Modifier.weight(1f).padding(horizontal = Space.sm), style = MaterialTheme.typography.titleMedium,
            )
            IconButton({ vm.ask(state.selected) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.offline_delete)) }
        }
    }
}

private fun LazyGridScope.title(key: String, text: @Composable () -> String) =
    item(key, span = { GridItemSpan(maxLineSpan) }) {
        Text(
            text(), Modifier.padding(top = Space.lg).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
    }

private fun LazyGridScope.subtitle(key: String, text: @Composable () -> String) =
    item(key, span = { GridItemSpan(maxLineSpan) }) {
        Text(
            text(), Modifier.padding(top = Space.sm).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = Brand.Muted,
        )
    }

private fun LazyGridScope.rows(records: List<Record>, state: OfflineState, vm: OfflineViewModel, onPlay: (Record) -> Unit) =
    items(records, key = { it.id }) { record ->
        DownloadRow(record, record.id in state.missing, record.id in state.selected, state.selected.isNotEmpty(), vm, onPlay)
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(
    record: Record,
    missing: Boolean,
    ticked: Boolean,
    selecting: Boolean,
    vm: OfflineViewModel,
    onPlay: (Record) -> Unit,
) {
    val context = LocalContext.current
    val entry = record.entry
    val item = entry.item
    val name = if (item.type == "Episode") listOfNotNull(episodeCode(item), item.name).joinToString(" · ") else item.name
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).combinedClickable(
            onLongClickLabel = stringResource(R.string.offline_select),
            onLongClick = { vm.toggle(record.id) },
            onClick = { if (selecting) vm.toggle(record.id) else onPlay(record) },
        ).padding(vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(ticked, { vm.toggle(record.id) })
        val square = item.type == "Audio" || item.type == "MusicAlbum" || item.type == "Playlist"
        Artwork(vm.artwork(record.id), item.type, Modifier.width(56.dp).aspectRatio(if (square) 1f else 2f / 3f), corner = 8.dp)
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            if (entry.status != DownloadStatus.Done && item.type == "Episode") {
                item.seriesName?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Brand.Muted) }
            }
            val size = Formatter.formatShortFileSize(context, entry.bytes)
            val total = entry.totalBytes
            val status = when {
                missing -> stringResource(R.string.offline_missing)
                entry.status == DownloadStatus.Failed -> failureText(record.reason)
                entry.status == DownloadStatus.Queued -> stringResource(R.string.offline_waiting)
                entry.status == DownloadStatus.Running ->
                    if (total != null) stringResource(R.string.offline_progress, size, Formatter.formatShortFileSize(context, total))
                    else stringResource(R.string.offline_downloading, size)
                else -> size
            }
            val bad = missing || entry.status == DownloadStatus.Failed
            Text(status, style = MaterialTheme.typography.bodySmall, color = if (bad) MaterialTheme.colorScheme.error else Brand.Muted)
            if (entry.status == DownloadStatus.Running) {
                Box(Modifier.padding(top = Space.xs)) {
                    if (total != null && total > 0) ProgressSliver((entry.bytes.toFloat() / total).coerceIn(0f, 1f))
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else {
                item.progress?.let { ProgressSliver(it, Modifier.padding(top = Space.xs)) }
            }
        }
        if (!selecting) {
            if (entry.status == DownloadStatus.Failed || missing) {
                IconButton({ vm.retry(record.id) }) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.common_retry))
                }
            }
            if (entry.status == DownloadStatus.Done) {
                IconButton({ vm.ask(setOf(record.id)) }) { Icon(Icons.Rounded.Delete, stringResource(R.string.offline_delete)) }
            } else {
                IconButton({ vm.cancel(record.id) }) { Icon(Icons.Rounded.Close, stringResource(R.string.offline_cancel_download)) }
            }
        }
    }
}

@Composable
private fun failureText(reason: FailReason?) = stringResource(
    when (reason) {
        FailReason.NoSpace -> R.string.offline_failed_space
        FailReason.NotAllowed -> R.string.offline_failed_not_allowed
        FailReason.NotFound -> R.string.offline_failed_not_found
        FailReason.Server -> R.string.offline_failed_server
        FailReason.Network -> R.string.offline_failed_network
        else -> R.string.offline_failed
    },
)
