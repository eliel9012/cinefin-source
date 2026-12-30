package meulab.cinelume.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.ui.components.*
import meulab.cinelume.ui.shell.DetailRoute
import meulab.cinelume.ui.shell.PlayerRoute
import meulab.cinelume.ui.shell.open
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

@Composable
fun DetailScreen(nav: NavController, id: String) {
    val app = LocalApp.current
    val vm = viewModel(key = "detail-$id") { DetailViewModel(app, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val revision by app.libraryRevision.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val failed = stringResource(R.string.detail_action_failed)

    LaunchedEffect(revision) { vm.load() }
    LaunchedEffect(Unit) { vm.actionFailed.collect { snackbar.showSnackbar(failed) } }

    Box(Modifier.fillMaxSize()) {
        (state as? Load.Ready)?.value?.item?.let { item -> app.api?.let { Wash(it, item) } }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            IconButton({ nav.popBackStack() }, Modifier.padding(horizontal = Space.sm).size(48.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
            }
            when (val s = state) {
                Load.Busy -> BusyBox()
                is Load.Failed -> ErrorBox(s.error, vm::load)
                is Load.Ready -> DetailContent(nav, vm, s.value)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

/** A soft colour wash from the artwork: a tiny image stretched is blurred on every Android version. */
@Composable
private fun Wash(api: JellyfinApi, item: Item) {
    val url = washUrl(api, item) ?: return
    Box(Modifier.fillMaxWidth().height(520.dp)) {
        AsyncImage(
            ImageRequest.Builder(LocalPlatformContext.current).data(url).size(32).build(), null,
            Modifier.matchParentSize(), alpha = 0.55f, contentScale = ContentScale.Crop,
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, Brand.Ink))))
    }
}

private fun washUrl(api: JellyfinApi, item: Item): String? = when {
    item.backdropTags.isNotEmpty() -> api.image(item.id, ImageKind.Backdrop, item.backdropTags.first(), 64)
    item.parentBackdropId != null -> api.image(item.parentBackdropId, ImageKind.Backdrop, item.parentBackdropTags.firstOrNull(), 64)
    else -> posterUrl(api, item, 64)
}

@Composable
private fun DetailContent(nav: NavController, vm: DetailViewModel, data: DetailData) {
    val app = LocalApp.current
    val api = app.api ?: return
    val m = metrics()
    val downloads by app.downloads.entries.collectAsStateWithLifecycle()
    val entries = remember(downloads) { downloads.associateBy { it.item.id } }
    var seasonConfirm by remember { mutableStateOf<List<Item>?>(null) }
    var deleteConfirm by remember { mutableStateOf<String?>(null) }
    val item = data.item
    val play: (Item, Long) -> Unit = { target, start -> nav.navigate(PlayerRoute(target.id, start)) }
    val openSeries: () -> Unit = { item.seriesId?.let { nav.navigate(DetailRoute(it)) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.xxl), verticalArrangement = Arrangement.spacedBy(Space.lg)) {
        item(key = "header") {
            val actions = @Composable {
                Actions(
                    data, entries[item.id], play,
                    onPlayed = { vm.setPlayed(item, !item.userData.played) },
                    onFavorite = { vm.setFavorite(item, !item.userData.favorite) },
                    onDownload = { ui ->
                        when (ui) {
                            DownloadUi.None -> app.downloads.enqueue(item)
                            DownloadUi.Failed -> app.downloads.retry(item.id)
                            DownloadUi.Done -> deleteConfirm = item.id
                            else -> app.downloads.cancel(item.id)
                        }
                    },
                )
            }
            Header(api, data, actions, openSeries, onChapter = { play(item, it) })
        }

        if (data.isShow) {
            item(key = "season-picker") {
                Row(Modifier.padding(horizontal = m.page), verticalAlignment = Alignment.CenterVertically) {
                    SeasonPicker(data, vm::selectSeason)
                    Spacer(Modifier.weight(1f))
                    val wanted = episodesToDownload(data.seasonEpisodes, downloads)
                    if (data.seasonEpisodes.isNotEmpty()) {
                        TextButton({ seasonConfirm = wanted }, Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Rounded.DownloadForOffline, null)
                            Spacer(Modifier.width(Space.sm))
                            Text(stringResource(R.string.detail_download_season))
                        }
                    }
                }
            }
            if (data.seasonEpisodes.isEmpty()) {
                item(key = "no-episodes") { MessageBox(stringResource(R.string.detail_no_episodes), Modifier.fillMaxWidth()) }
            }
            items(data.seasonEpisodes, key = { "e-${it.id}" }) { episode ->
                EpisodeRow(
                    api, episode, downloadUi(entries[episode.id]),
                    onOpen = { nav.navigate(DetailRoute(episode.id)) }, onPlay = { play(episode, -1) },
                    modifier = Modifier.padding(horizontal = m.page),
                )
            }
        }

        if (item.people.isNotEmpty()) item(key = "cast") { CastRail(api, item.people) }
        if (data.similar.isNotEmpty()) {
            item(key = "similar") { MediaRail(stringResource(R.string.detail_similar), data.similar, { nav.open(it) }) }
        }
    }

    seasonConfirm?.let { wanted ->
        val resources = LocalResources.current
        AlertDialog(
            onDismissRequest = { seasonConfirm = null },
            title = { Text(stringResource(R.string.detail_season_confirm_title)) },
            text = {
                Text(
                    if (wanted.isEmpty()) stringResource(R.string.detail_season_all_downloaded)
                    else resources.getQuantityString(R.plurals.detail_season_confirm_body, wanted.size, wanted.size),
                )
            },
            confirmButton = {
                TextButton({ wanted.forEach(app.downloads::enqueue); seasonConfirm = null }) {
                    Text(stringResource(if (wanted.isEmpty()) R.string.common_close else R.string.detail_download))
                }
            },
            dismissButton = if (wanted.isEmpty()) null else {
                { TextButton({ seasonConfirm = null }) { Text(stringResource(R.string.common_cancel)) } }
            },
        )
    }

    deleteConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirm = null },
            title = { Text(stringResource(R.string.detail_delete_download_title)) },
            text = { Text(stringResource(R.string.detail_delete_download_body)) },
            confirmButton = { TextButton({ app.downloads.delete(target); deleteConfirm = null }) { Text(stringResource(R.string.detail_delete)) } },
            dismissButton = { TextButton({ deleteConfirm = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}
