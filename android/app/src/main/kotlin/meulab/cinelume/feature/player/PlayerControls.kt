package meulab.cinelume.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp
import meulab.cinelume.R
import meulab.cinelume.core.TICKS_PER_MS
import meulab.cinelume.ui.components.episodeCode

@Composable
internal fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) =
    ControlButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back), onBack, modifier)

@Composable
private fun ControlButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 48.dp) =
    IconButton(onClick, modifier.size(size), colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White)) {
        Icon(icon, label, Modifier.size(size * 0.58f))
    }

@Composable
internal fun Controls(
    state: PlaybackState,
    ticker: Ticker,
    fill: Boolean,
    onBack: () -> Unit,
    onToggle: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbing: (Boolean) -> Unit,
    onFill: () -> Unit,
    onPip: (() -> Unit)?,
    onSheet: (Sheet) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Black.copy(0.7f), 0.3f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(0.8f)))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                val item = state.item
                Text(item?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White, style = MaterialTheme.typography.titleMedium)
                val below = item?.seriesName?.let { series -> listOfNotNull(series, episodeCode(item)).joinToString(" · ") }
                if (below != null) Text(below, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(0.75f), style = MaterialTheme.typography.bodySmall)
            }
            if (onPip != null) ControlButton(Icons.Rounded.PictureInPictureAlt, stringResource(R.string.player_pip), onPip)
            ControlButton(
                if (fill) Icons.Rounded.FitScreen else Icons.Rounded.CropFree,
                stringResource(if (fill) R.string.player_fit else R.string.player_fill), onFill,
            )
            if (state.item?.chapters.orEmpty().size > 1) {
                ControlButton(Icons.AutoMirrored.Rounded.List, stringResource(R.string.player_chapters), { onSheet(Sheet.Chapters) })
            }
            ControlButton(Icons.Rounded.Tune, stringResource(R.string.player_options), { onSheet(Sheet.Options) })
        }

        // Playback direction does not mirror in right-to-left languages.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                ControlButton(Icons.Rounded.Replay10, stringResource(R.string.player_seek_back, 10), { onSeekBy(-10_000) }, size = 64.dp)
                IconButton(
                    onToggle,
                    Modifier.size(80.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onPrimary),
                ) {
                    Icon(
                        if (ticker.playRequested) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (ticker.playRequested) R.string.player_pause else R.string.common_play),
                        Modifier.size(48.dp),
                    )
                }
                ControlButton(Icons.Rounded.Forward10, stringResource(R.string.player_seek_forward, 10), { onSeekBy(10_000) }, size = 64.dp)
            }
            Scrubber(state, ticker, onSeekTo, onScrubbing, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Scrubber(state: PlaybackState, ticker: Ticker, onSeekTo: (Long) -> Unit, onScrubbing: (Boolean) -> Unit, modifier: Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    // Until the stream opens there is no duration: keep the bar empty instead of full.
    val known = ticker.durationMs > 0
    val duration = ticker.durationMs.coerceAtLeast(1)
    val value = if (!known) 0f else drag ?: (ticker.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = (value * duration).toLong()
    val marks = state.item?.chapters.orEmpty().map { it.startTicks / TICKS_PER_MS }.filter { it in 1 until duration }
    val label = stringResource(R.string.player_position)
    val spoken = stringResource(R.string.player_time_of, timeText(shown), timeText(ticker.durationMs))
    val primary = MaterialTheme.colorScheme.primary

    Column(modifier.fillMaxWidth().widthIn(max = 1000.dp).padding(horizontal = 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(32.dp)) {
            if (drag != null) {
                val bubble = 88.dp
                Text(
                    timeText(shown),
                    Modifier
                        .offset(x = ((maxWidth - bubble) * value))
                        .width(bubble)
                        .background(Color.Black.copy(0.8f), RoundedCornerShape(12.dp))
                        .padding(vertical = 4.dp),
                    color = Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        val slider = rememberSliderState(value)
        if (drag == null) slider.value = value
        Slider(
            state = slider,
            enabled = known,
            onValueChange = { slider.value = it; drag = it; onScrubbing(true) },
            onValueChangeFinished = {
                drag?.let { onSeekTo((it * duration).toLong()) }
                drag = null
                onScrubbing(false)
            },
            modifier = Modifier.semantics { contentDescription = label; stateDescription = spoken },
            track = {
                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                    val y = size.height / 2
                    fun line(to: Float, color: Color) = drawLine(color, Offset(0f, y), Offset(size.width * to, y), size.height)
                    line(1f, Color.White.copy(0.25f))
                    if (known) line((ticker.bufferedMs.toFloat() / duration).coerceIn(0f, 1f), Color.White.copy(0.5f))
                    line(value, primary)
                    marks.forEach {
                        val x = size.width * it / duration
                        drawLine(Color.Black, Offset(x - 1.5.dp.toPx(), y), Offset(x + 1.5.dp.toPx(), y), size.height)
                    }
                }
            },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(timeText(shown), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            Text(timeText(ticker.durationMs), color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** The skip button and the next-episode card, at the bottom end above the scrubber. */
@Composable
internal fun UpNext(overlay: Overlay, controlsVisible: Boolean, onSkip: () -> Unit, onPlayNext: () -> Unit, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        val corner = Modifier.align(Alignment.BottomEnd).padding(bottom = if (controlsVisible) 104.dp else 8.dp)
        val next = overlay.next
        val skip = overlay.skip
        if (next != null) {
            Surface(corner.widthIn(max = 360.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.player_up_next), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    Text(
                        listOfNotNull(episodeCode(next.item), next.item.name).joinToString(" · "),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.player_starts_in, next.secondsLeft), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onPlayNext) { Text(stringResource(R.string.player_play_now)) }
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
                    }
                }
            }
        } else if (skip != null) {
            Button(onClick = onSkip, modifier = corner) {
                Text(
                    stringResource(
                        when (skip.kind) {
                            SkipKind.Intro -> R.string.player_skip_intro
                            SkipKind.Recap -> R.string.player_skip_recap
                            SkipKind.Credits -> R.string.player_skip_credits
                        },
                    ),
                )
            }
        }
    }
}
