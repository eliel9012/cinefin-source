package meulab.cinelume.feature.xr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import meulab.cinelume.R
import meulab.cinelume.ui.theme.CinelumeTheme

private const val HIDE_AFTER_MS = 6_000L

/** Transport, seat and exit. Hides itself while the film plays; a tap on its area or the screen brings it back. */
@Composable
internal fun CinemaControls(
    player: Player,
    seat: CinemaSeat,
    onSeat: (CinemaSeat) -> Unit,
    roomFailed: Boolean,
    wake: Int,
    onWake: () -> Unit,
    onExit: () -> Unit,
) {
    var playing by remember { mutableStateOf(player.playWhenReady && player.playbackState != Player.STATE_ENDED) }
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration) }
    var scrub by remember { mutableFloatStateOf(-1f) }
    var visible by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    val wakeNow by rememberUpdatedState(onWake)

    LaunchedEffect(player) {
        while (true) {
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            position = player.currentPosition
            duration = player.duration
            delay(250)
        }
    }
    LaunchedEffect(wake, touched, playing, scrub < 0f) {
        visible = true
        if (playing && scrub < 0f) {
            delay(HIDE_AFTER_MS)
            visible = false
        }
    }

    CinelumeTheme {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                // Seen on the way down, so using a control also restarts the countdown.
                awaitPointerEventScope {
                    while (true) {
                        val type = awaitPointerEvent(PointerEventPass.Initial).type
                        if (type == PointerEventType.Press) {
                            touched++
                            wakeNow()
                        }
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val total = duration.coerceAtLeast(0)
                            val shown = if (scrub >= 0f) (scrub * total).toLong() else position
                            Text(clockTime(shown), style = MaterialTheme.typography.labelLarge)
                            val label = stringResource(R.string.xr_position)
                            Slider(
                                value = if (scrub >= 0f) scrub else if (total > 0) (position.toFloat() / total).coerceIn(0f, 1f) else 0f,
                                onValueChange = { scrub = it },
                                onValueChangeFinished = {
                                    if (scrub >= 0f && total > 0) player.seekTo((scrub * total).toLong())
                                    position = player.currentPosition
                                    scrub = -1f
                                },
                                enabled = total > 0 && player.isCurrentMediaItemSeekable,
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = label },
                            )
                            Text(clockTime(total), style = MaterialTheme.typography.labelLarge)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            IconButton(onClick = { player.jump(-10_000) }, Modifier.size(56.dp)) {
                                Icon(Icons.Filled.Replay10, stringResource(R.string.xr_back_10))
                            }
                            FilledIconButton(
                                onClick = {
                                    if (playing) {
                                        player.pause()
                                    } else {
                                        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                                        player.play()
                                    }
                                    playing = !playing
                                },
                                Modifier.size(64.dp),
                            ) {
                                if (playing) Icon(Icons.Filled.Pause, stringResource(R.string.xr_pause))
                                else Icon(Icons.Filled.PlayArrow, stringResource(R.string.common_play))
                            }
                            IconButton(onClick = { player.jump(10_000) }, Modifier.size(56.dp)) {
                                Icon(Icons.Filled.Forward10, stringResource(R.string.xr_forward_10))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.xr_seat), style = MaterialTheme.typography.labelLarge)
                            CinemaSeat.entries.forEach { option ->
                                Spacer(Modifier.width(8.dp))
                                FilterChip(
                                    selected = option == seat,
                                    onClick = { onSeat(option) },
                                    label = { Text(stringResource(option.label)) },
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = onExit) { Text(stringResource(R.string.xr_exit_cinema)) }
                        }
                        if (roomFailed) {
                            Text(stringResource(R.string.xr_room_failed), color = MaterialTheme.colorScheme.error)
                        }
                        CinemaCredit()
                    }
                }
            }
        }
    }
}

private fun Player.jump(delta: Long) = seekTo(jumpTarget(currentPosition, delta, duration))

private val CinemaSeat.label: Int
    get() = when (this) {
        CinemaSeat.Back -> R.string.xr_last_row
        CinemaSeat.Middle -> R.string.xr_middle
        CinemaSeat.Front -> R.string.xr_front
    }
