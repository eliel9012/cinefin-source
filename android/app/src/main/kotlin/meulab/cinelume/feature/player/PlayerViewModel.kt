package meulab.cinelume.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaSegment
import meulab.cinelume.ui.shell.PlayerRoute

data class Ticker(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val playing: Boolean = false,
    /** Wants to play, even while buffering. */
    val playRequested: Boolean = true,
    val buffering: Boolean = false,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
)

data class NextUp(val item: Item, val secondsLeft: Int)

data class Overlay(val skip: Skip? = null, val next: NextUp? = null)

class PlayerViewModel(private val app: AppContainer, route: PlayerRoute) : ViewModel() {
    val controller = PlaybackController(app, route.id, route.startMs, route.offline)
    private val player: Player get() = controller.player

    private val _ticker = MutableStateFlow(Ticker())
    val ticker: StateFlow<Ticker> = _ticker.asStateFlow()
    private val _overlay = MutableStateFlow(Overlay())
    val overlay: StateFlow<Overlay> = _overlay.asStateFlow()
    /** Set when the video ended and nothing follows, so the screen can close. */
    private val _finished = MutableStateFlow(false)
    val finished: StateFlow<Boolean> = _finished.asStateFlow()

    private var segments: List<MediaSegment> = emptyList()
    private var following: Item? = null
    private var itemData: Job? = null
    private var dismissed = false
    private var countdownMs = NEXT_COUNTDOWN_SECONDS * 1_000L
    private val skipped = mutableSetOf<Skip>()

    init {
        viewModelScope.launch {
            controller.state.distinctUntilChangedBy { it.item?.id }.collect { state -> state.item?.let(::loadExtras) }
        }
        viewModelScope.launch {
            while (isActive) {
                tick(TICK_MS)
                delay(TICK_MS)
            }
        }
    }

    fun toggle() {
        if (controller.state.value.ended) {
            player.seekTo(0)
            player.play()
        } else if (player.playWhenReady) {
            player.pause()
        } else {
            player.play()
        }
        tick(0)
    }

    fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

    fun seekTo(positionMs: Long) {
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        player.seekTo(positionMs.coerceIn(0, duration))
        tick(0)
    }

    fun skip() {
        val skip = _overlay.value.skip ?: return
        val duration = _ticker.value.durationMs
        if (skip.kind == SkipKind.Credits && following != null && duration - skip.endMs < 3_000) playNext()
        else seekTo(skip.endMs)
    }

    fun playNext() {
        val next = following ?: return
        following = null
        _overlay.value = Overlay()
        controller.playItem(next.id)
    }

    fun dismissNext() {
        dismissed = true
        _overlay.update { it.copy(next = null) }
    }

    private fun loadExtras(item: Item) {
        itemData?.cancel()
        segments = emptyList()
        following = null
        dismissed = false
        countdownMs = NEXT_COUNTDOWN_SECONDS * 1_000L
        skipped.clear()
        _finished.value = false
        _overlay.value = Overlay()
        val api = app.api ?: return
        itemData = viewModelScope.launch {
            launch { segments = optional { api.segments(item.id) } ?: emptyList() }
            val series = item.seriesId
            if (item.type == "Episode" && series != null) {
                following = optional { nextEpisode(api.episodes(series), item.id) }
            }
        }
    }

    /** Skip markers and the next episode are extras: playback goes on without them. */
    private suspend fun <T> optional(call: suspend () -> T): T? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        null
    }

    private fun tick(elapsedMs: Long) {
        val state = controller.state.value
        val duration = player.duration.takeIf { it != C.TIME_UNSET && !state.loading } ?: state.item?.runtimeMs ?: 0
        val position = controller.position()
        _ticker.value = Ticker(
            positionMs = position,
            durationMs = duration,
            bufferedMs = player.bufferedPosition,
            playing = player.isPlaying,
            playRequested = player.playWhenReady && !state.ended,
            buffering = state.loading || player.playbackState == Player.STATE_BUFFERING,
            videoWidth = player.videoSize.width,
            videoHeight = player.videoSize.height,
        )
        if (state.loading || state.error != null) return

        var skip = activeSkip(segments, position)
        if (skip != null && skip.kind != SkipKind.Credits && state.settings.skipIntroAutomatically && skipped.add(skip)) {
            seekTo(skip.endMs)
            skip = null
        }

        val next = following?.takeIf { state.settings.autoPlayNext && !dismissed }
        var card: NextUp? = null
        if (next != null && (state.ended || inNextEpisodeWindow(segments, position, duration))) {
            if (player.isPlaying) countdownMs -= elapsedMs
            if (state.ended || countdownMs <= 0) {
                playNext()
                return
            }
            card = NextUp(next, ((countdownMs + 999) / 1_000).toInt())
        } else if (next != null) {
            countdownMs = NEXT_COUNTDOWN_SECONDS * 1_000L
        }
        // The next-episode card replaces the credits button.
        _overlay.value = Overlay(skip.takeUnless { card != null && it?.kind == SkipKind.Credits }, card)
        if (state.ended && next == null) _finished.value = true
    }

    override fun onCleared() = controller.release()

    private companion object {
        const val TICK_MS = 500L
    }
}
