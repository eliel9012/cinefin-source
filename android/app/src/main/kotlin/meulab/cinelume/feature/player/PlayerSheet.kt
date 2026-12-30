package meulab.cinelume.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import meulab.cinelume.R
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.TICKS_PER_MS
import java.text.NumberFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSheet(
    which: Sheet,
    state: PlaybackState,
    positionMs: Long,
    onDismiss: () -> Unit,
    onAudio: (Int) -> Unit,
    onSubtitle: (Int) -> Unit,
    onQuality: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onSeek: (Long) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth()) {
            when (which) {
                Sheet.Chapters -> chapters(state, positionMs, onSeek)
                Sheet.Options -> options(state, onAudio, onSubtitle, onQuality, onSpeed)
            }
        }
    }
}

private fun LazyListScope.header(text: Int) = item {
    Text(
        stringResource(text),
        Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit, trailing: String? = null) = Row(
    Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 24.dp, vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, onClick = null)
    Text(text, Modifier.weight(1f))
    if (trailing != null) Text(trailing, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun trackName(stream: MediaStream, number: Int): String =
    stream.displayTitle ?: stream.title ?: stream.language ?: stringResource(R.string.player_track_number, number)

private fun LazyListScope.options(
    state: PlaybackState,
    onAudio: (Int) -> Unit,
    onSubtitle: (Int) -> Unit,
    onQuality: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
) {
    val streams = state.source?.streams.orEmpty()
    val audio = streams.filter { it.type == "Audio" }
    if (audio.isNotEmpty()) {
        header(R.string.player_audio)
        itemsIndexed(audio) { i, s -> Choice(trackName(s, i + 1), s.index == state.tracks.audio, { onAudio(s.index) }) }
    }
    val subtitles = streams.filter { it.type == "Subtitle" }
    if (subtitles.isNotEmpty()) {
        header(R.string.player_subtitles)
        item { Choice(stringResource(R.string.player_off), state.tracks.subtitle < 0, { onSubtitle(-1) }) }
        itemsIndexed(subtitles) { i, s -> Choice(trackName(s, i + 1), s.index == state.tracks.subtitle, { onSubtitle(s.index) }) }
    }
    if (!state.local) {
        header(R.string.player_quality)
        itemsIndexed(QUALITY_STEPS) { _, rate ->
            val label = if (rate == 0) stringResource(R.string.player_original_quality)
            else stringResource(R.string.player_mbps, NumberFormat.getNumberInstance().format(rate / 1_000_000.0))
            Choice(label, state.quality == rate, { onQuality(rate) })
        }
    }
    header(R.string.player_speed)
    item {
        FlowRow(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SPEEDS.forEach { speed ->
                FilterChip(
                    selected = state.speed == speed,
                    onClick = { onSpeed(speed) },
                    label = {
                        Text(if (speed == 1f) stringResource(R.string.player_normal_speed) else NumberFormat.getNumberInstance().format(speed) + "×")
                    },
                )
            }
        }
    }
}

private fun LazyListScope.chapters(state: PlaybackState, positionMs: Long, onSeek: (Long) -> Unit) {
    val chapters = state.item?.chapters.orEmpty()
    val current = chapters.indexOfLast { it.startTicks / TICKS_PER_MS <= positionMs }
    header(R.string.player_chapters)
    itemsIndexed(chapters) { i, chapter ->
        val start = chapter.startTicks / TICKS_PER_MS
        Choice(
            chapter.name?.takeIf(String::isNotBlank) ?: stringResource(R.string.player_chapter_number, i + 1),
            i == current, { onSeek(start) }, timeText(start),
        )
    }
}
