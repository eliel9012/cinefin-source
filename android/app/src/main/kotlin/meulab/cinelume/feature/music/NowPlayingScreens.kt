package meulab.cinelume.feature.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.MusicState
import meulab.cinelume.core.RepeatMode
import meulab.cinelume.ui.components.*
import meulab.cinelume.ui.shell.ArtistRoute
import meulab.cinelume.ui.shell.NowPlayingRoute
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Radius
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

/** Slim bar above the navigation. Draws nothing while the queue is empty. */
@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val app = LocalApp.current
    val state by app.music.state.collectAsStateWithLifecycle()
    val song = state.current ?: return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        // On tablets there is no bar underneath, so this one clears the system navigation.
        val inset = if (metrics().compact) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        Column(inset) {
            LinearProgressIndicator(
                progress = { if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp), gapSize = 0.dp, drawStopIndicator = {},
            )
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.music_now_playing), onClick = onOpen)
                    .padding(horizontal = Space.md, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(artOf(app, song, 160), "Audio", Modifier.size(44.dp), Radius.chip)
                Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
                    Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    val second = if (state.failed) stringResource(R.string.music_song_failed) else song.artists.joinToString(", ").ifEmpty { song.albumArtist.orEmpty() }
                    Text(second, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
                }
                IconButton({ app.music.toggle() }) { PlayPauseIcon(state) }
                IconButton({ app.music.next() }) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.music_next)) }
            }
        }
    }
}

@Composable
private fun PlayPauseIcon(state: MusicState, modifier: Modifier = Modifier) = Icon(
    if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
    stringResource(if (state.playing) R.string.music_pause else R.string.common_play),
    modifier,
)

private enum class Side { Art, Lyrics, Queue }

@Composable
fun NowPlayingScreen(nav: NavController) {
    val app = LocalApp.current
    val state by app.music.state.collectAsStateWithLifecycle()
    val song = state.current
    if (song == null) {
        // The queue ended or was cleared: there is nothing left to show.
        LaunchedEffect(Unit) { nav.popBackStack(NowPlayingRoute, inclusive = true) }
        return
    }
    val lyrics = viewModel { LyricsViewModel(app) }
    var side by rememberSaveable { mutableStateOf(Side.Art) }
    val color = rememberArtColor(artOf(app, song, 800))
    BoxWithConstraints(Modifier.fillMaxSize().background(Brand.Ink).wash(color)) {
        val twoPanes = maxWidth > maxHeight || maxWidth >= 840.dp
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ nav.popBackStack() }) { Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.common_close)) }
                Text(
                    stringResource(R.string.music_now_playing), Modifier.weight(1f).semantics { heading() },
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall,
                )
                SleepButton(app)
            }
            val art: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier, Alignment.Center) {
                    Artwork(artOf(app, song, 800), "Audio", Modifier.widthIn(max = 520.dp).heightIn(max = 520.dp).aspectRatio(1f), Radius.card)
                }
            }
            val controls: @Composable () -> Unit = {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(song.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    ArtistLine(nav, app, state)
                    Scrubber(app, state)
                    Transport(app, state)
                }
            }
            val panel: @Composable (Side, Modifier) -> Unit = { which, modifier ->
                when (which) {
                    Side.Queue -> Queue(app, state, modifier)
                    Side.Lyrics -> LyricsPanel(app, lyrics, state, modifier)
                    Side.Art -> art(modifier)
                }
            }
            if (twoPanes) {
                Row(Modifier.weight(1f).padding(horizontal = Space.lg)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        art(Modifier.weight(1f).fillMaxWidth().padding(Space.sm))
                        controls()
                    }
                    Spacer(Modifier.width(Space.xl))
                    val shown = if (side == Side.Art) Side.Queue else side
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SideChips(shown) { side = it }
                        panel(shown, Modifier.weight(1f).fillMaxWidth())
                    }
                }
            } else {
                Column(Modifier.weight(1f).padding(horizontal = Space.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                    panel(side, Modifier.weight(1f).fillMaxWidth())
                    Spacer(Modifier.height(Space.md))
                    controls()
                    SideChips(side) { side = if (side == it) Side.Art else it }
                }
            }
        }
    }
}

@Composable
private fun SideChips(selected: Side, onPick: (Side) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        FilterChip(
            selected == Side.Lyrics, { onPick(Side.Lyrics) }, { Text(stringResource(R.string.music_lyrics)) },
            leadingIcon = { Icon(Icons.Rounded.Lyrics, null) },
        )
        FilterChip(
            selected == Side.Queue, { onPick(Side.Queue) }, { Text(stringResource(R.string.music_queue)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
        )
    }
}

@Composable
private fun ArtistLine(nav: NavController, app: AppContainer, state: MusicState) {
    val song = state.current ?: return
    val name = song.artists.joinToString(", ").ifEmpty { song.albumArtist.orEmpty() }
    val id = song.albumArtists.firstOrNull()?.id
    when {
        state.failed -> Text(stringResource(R.string.music_song_failed), color = MaterialTheme.colorScheme.error)
        id != null -> TextButton({ nav.popBackStack(); nav.navigate(ArtistRoute(id)) }) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        else -> Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Brand.Muted)
    }
}

@Composable
private fun Scrubber(app: AppContainer, state: MusicState) {
    var dragged by remember(state.current?.id) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1)
    val shown = dragged?.toLong() ?: state.positionMs.coerceAtMost(duration)
    val label = stringResource(R.string.music_position)
    Slider(
        value = shown.toFloat(),
        onValueChange = { dragged = it },
        onValueChangeFinished = { dragged?.let { app.music.seekTo(it.toLong()) }; dragged = null },
        valueRange = 0f..duration.toFloat(),
        enabled = state.durationMs > 0,
        modifier = Modifier.semantics { contentDescription = label; stateDescription = clock(shown) },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock(shown), style = MaterialTheme.typography.labelSmall, color = Brand.Muted)
        Text(clock(state.durationMs), style = MaterialTheme.typography.labelSmall, color = Brand.Muted)
    }
}

@Composable
private fun Transport(app: AppContainer, state: MusicState) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        IconToggleButton(state.shuffle, { app.music.setShuffle(it) }) {
            Icon(Icons.Rounded.Shuffle, stringResource(R.string.music_shuffle), tint = if (state.shuffle) Brand.Amber else Color.White)
        }
        IconButton({ app.music.previous() }, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.music_previous), Modifier.size(36.dp))
        }
        Box(Modifier.size(72.dp), Alignment.Center) {
            FilledIconButton({ app.music.toggle() }, Modifier.fillMaxSize()) { PlayPauseIcon(state, Modifier.size(40.dp)) }
            if (state.buffering) CircularProgressIndicator(Modifier.fillMaxSize(), color = Color.White)
        }
        IconButton({ app.music.next() }, Modifier.size(56.dp)) {
            Icon(Icons.Rounded.SkipNext, stringResource(R.string.music_next), Modifier.size(36.dp))
        }
        val repeat = stringResource(
            when (state.repeat) {
                RepeatMode.Off -> R.string.music_off
                RepeatMode.All -> R.string.music_repeat_all
                RepeatMode.One -> R.string.music_repeat_one
            },
        )
        IconButton(
            { app.music.setRepeat(RepeatMode.entries[(state.repeat.ordinal + 1) % RepeatMode.entries.size]) },
            Modifier.semantics { stateDescription = repeat },
        ) {
            Icon(
                if (state.repeat == RepeatMode.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                stringResource(R.string.music_repeat),
                tint = if (state.repeat == RepeatMode.Off) Color.White else Brand.Amber,
            )
        }
    }
}

@Composable
private fun SleepButton(app: AppContainer) {
    val timer = (app.music as? MusicPlayerImpl)?.sleepTimer ?: return
    val mode by timer.mode.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) {
            Icon(Icons.Rounded.Bedtime, stringResource(R.string.music_sleep_timer), tint = if (mode != null) Brand.Amber else Color.White)
        }
        DropdownMenu(open, { open = false }) {
            val options = listOf(null) + listOf(15, 30, 45, 60).map { Sleep.After(it) } + Sleep.EndOfTrack
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            when (option) {
                                null -> stringResource(R.string.music_off)
                                is Sleep.After -> stringResource(R.string.common_minutes, option.minutes)
                                Sleep.EndOfTrack -> stringResource(R.string.music_sleep_end_of_track)
                            },
                        )
                    },
                    onClick = { timer.set(option); open = false },
                    trailingIcon = { RadioButton(mode == option, null) },
                )
            }
        }
    }
}

@Composable
private fun Queue(app: AppContainer, state: MusicState, modifier: Modifier) {
    val list = rememberLazyListState(state.index.coerceAtLeast(0))
    LazyColumn(modifier, list) {
        itemsIndexed(state.queue) { index, song ->
            SongRow(song, app, { app.music.skipToIndex(index) }, current = index == state.index) {
                IconButton({ app.music.removeFromQueue(index) }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.music_remove_from_queue), tint = Brand.Muted)
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(app: AppContainer, model: LyricsViewModel, state: MusicState, modifier: Modifier) {
    val id = state.current?.id ?: return
    LaunchedEffect(id) { model.show(id) }
    when (val load = model.lyrics) {
        Load.Busy -> BusyBox(modifier)
        is Load.Failed -> ErrorBox(load.error, { model.show(id, force = true) }, modifier)
        is Load.Ready -> {
            val words = load.value
            if (words == null) {
                MessageBox(stringResource(R.string.music_no_lyrics), modifier)
                return
            }
            val current = words.lineAt(state.positionMs)
            val list = remember(words) { androidx.compose.foundation.lazy.LazyListState() }
            LaunchedEffect(words, current) {
                // Keeps the sung line a third of the way down.
                if (current >= 0 && !list.isScrollInProgress) list.animateScrollToItem(current, -list.layoutInfo.viewportSize.height / 3)
            }
            LazyColumn(modifier, list, contentPadding = PaddingValues(vertical = Space.xl)) {
                itemsIndexed(words.lines) { index, line ->
                    val seek = if (words.synced) Modifier.clickable(role = Role.Button) { app.music.seekTo(words.startsMs[index]) } else Modifier
                    Text(
                        line, Modifier.fillMaxWidth().then(seek).heightIn(min = if (words.synced) 48.dp else 0.dp).padding(horizontal = Space.sm, vertical = Space.sm),
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                        color = if (!words.synced || index == current) Color.White else Brand.Muted,
                    )
                }
            }
        }
    }
}
