package meulab.cinelume.feature.music

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.MusicPlayer
import meulab.cinelume.core.MusicState
import meulab.cinelume.core.RepeatMode
import meulab.cinelume.ui.components.posterUrl
import kotlin.random.Random

internal const val EXTRA_TRANSCODED = "transcoded"
internal const val EXTRA_MIME = "mime"

fun createMusicPlayer(app: AppContainer): MusicPlayer = MusicPlayerImpl(app)

/**
 * The UI side of playback: a MediaController bound to [PlaybackService]. Nothing is started until
 * something is played. All calls belong on the main thread.
 */
internal class MusicPlayerImpl(private val app: AppContainer) : MusicPlayer {
    private val _state = MutableStateFlow(MusicState())
    override val state: StateFlow<MusicState> = _state.asStateFlow()
    val sleepTimer = SleepTimer(app.scope) { pause() }

    private var connecting: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var ticker: Job? = null
    private var shuffle = false
    /** Every song of the queue by id; the player's playlist holds only ids and metadata. */
    private val songs = HashMap<String, Item>()
    private var originalOrder = emptyList<String>()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    override fun play(queue: List<Item>, index: Int, shuffle: Boolean) {
        val audio = queue.filter { it.type == "Audio" }
        if (audio.isEmpty() || app.api == null) return
        val wanted = queue.getOrNull(index)?.id
        val start = audio.indexOfFirst { it.id == wanted }.takeIf { it >= 0 } ?: if (shuffle) Random.nextInt(audio.size) else 0
        val order = if (shuffle) shuffledFrom(audio, start) else audio
        val first = if (shuffle) 0 else start
        this.shuffle = shuffle
        songs.clear()
        audio.forEach { songs[it.id] = it }
        originalOrder = audio.map { it.id }
        // Shown at once; the player takes over when it is connected.
        _state.value = MusicState(order, first, playing = true, buffering = true, durationMs = order[first].runtimeMs, shuffle = shuffle, repeat = _state.value.repeat)
        val repeat = _state.value.repeat
        connect { c ->
            c.repeatMode = repeat.toPlayer()
            c.setMediaItems(order.mapNotNull(::mediaItem), first, 0)
            c.prepare()
            c.play()
        }
    }

    override fun toggle() = withController { c ->
        when {
            c.playbackState == Player.STATE_IDLE -> { c.prepare(); c.play() }
            c.playbackState == Player.STATE_ENDED -> { c.seekTo(0, 0); c.play() }
            c.playWhenReady -> c.pause()
            else -> c.play()
        }
    }

    override fun pause() = withController { it.pause() }
    override fun next() = withController { if (it.hasNextMediaItem()) { it.seekToNextMediaItem(); resumeIfIdle(it) } }
    override fun previous() = withController { it.seekToPrevious(); resumeIfIdle(it) }

    override fun seekTo(positionMs: Long) = withController {
        if (it.isCurrentMediaItemSeekable) it.seekTo(positionMs.coerceAtLeast(0))
    }

    override fun skipToIndex(index: Int) = withController {
        if (index in 0 until it.mediaItemCount) {
            it.seekTo(index, 0)
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.play()
        }
    }

    override fun addToQueue(items: List<Item>) {
        val audio = items.filter { it.type == "Audio" }
        if (audio.isEmpty()) return
        if (_state.value.queue.isEmpty()) return play(audio, 0)
        audio.forEach { songs[it.id] = it }
        originalOrder = originalOrder + audio.map { it.id }
        withController { it.addMediaItems(audio.mapNotNull(::mediaItem)) }
    }

    override fun removeFromQueue(index: Int) {
        if (index !in _state.value.queue.indices) return
        if (_state.value.queue.size == 1) return stop()
        withController { if (index < it.mediaItemCount) it.removeMediaItem(index) }
    }

    /** Shuffling reorders the queue itself, so what is listed is what plays. */
    override fun setShuffle(on: Boolean) {
        if (on == shuffle) return
        shuffle = on
        _state.value = _state.value.copy(shuffle = on)
        withController { c ->
            val current = c.currentMediaItemIndex
            val ids = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }
            if (current !in ids.indices) return@withController
            val (before, after) = if (on) emptyList<String>() to ids.filterIndexed { i, _ -> i != current }.shuffled()
            else unshuffled(ids, current, originalOrder)
            // Replaced around the playing song, which is never touched and so never interrupted.
            c.removeMediaItems(current + 1, c.mediaItemCount)
            c.removeMediaItems(0, current)
            c.addMediaItems(0, before.mapNotNull { songs[it]?.let(::mediaItem) })
            c.addMediaItems(after.mapNotNull { songs[it]?.let(::mediaItem) })
        }
    }

    override fun setRepeat(mode: RepeatMode) {
        _state.value = _state.value.copy(repeat = mode)
        withController { it.repeatMode = mode.toPlayer() }
    }

    override fun stop() {
        sleepTimer.set(null)
        pending.clear()
        controller?.let {
            it.removeListener(listener)
            it.stop()
            it.clearMediaItems()
        }
        release()
        shuffle = false
        songs.clear()
        originalOrder = emptyList()
        _state.value = MusicState(repeat = _state.value.repeat)
    }

    private fun resumeIfIdle(c: MediaController) {
        if (c.playbackState == Player.STATE_IDLE) { c.prepare(); c.play() }
    }

    /** Runs [action] only if a player exists: asking to pause nothing must not start the service. */
    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else if (connecting != null) pending += action
    }

    private fun connect(action: (MediaController) -> Unit) {
        controller?.let { return action(it) }
        pending += action
        if (connecting != null) return
        val context = app.context
        val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(disconnected: MediaController) {
                    if (disconnected !== controller) return
                    release()
                    _state.value = MusicState(repeat = _state.value.repeat)
                }
            })
            .buildAsync()
        connecting = future
        future.addListener({
            if (connecting !== future) return@addListener
            val connected = runCatching { future.get() }.getOrNull()
            if (connected == null) {
                release()
                pending.clear()
                _state.value = _state.value.copy(playing = false, buffering = false, failed = true)
                return@addListener
            }
            controller = connected
            connected.addListener(listener)
            val actions = pending.toList()
            pending.clear()
            actions.forEach { it(connected) }
            publish(connected)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun release() {
        ticker?.cancel()
        ticker = null
        controller = null
        connecting?.let { MediaController.releaseFuture(it) }
        connecting = null
    }

    private fun publish(player: Player) {
        val queue = List(player.mediaItemCount) { songs[player.getMediaItemAt(it).mediaId] }.filterNotNull()
        val index = if (queue.isEmpty()) -1 else player.currentMediaItemIndex
        val over = player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED
        _state.value = MusicState(
            queue = queue,
            index = index,
            playing = player.playWhenReady && !over,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it > 0 } ?: queue.getOrNull(index)?.runtimeMs ?: 0,
            shuffle = shuffle,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.One
                Player.REPEAT_MODE_ALL -> RepeatMode.All
                else -> RepeatMode.Off
            },
            failed = player.playerError != null,
        )
        if (player.isPlaying && ticker == null) ticker = app.scope.launch {
            while (isActive) {
                delay(500)
                val c = controller ?: break
                _state.value = _state.value.copy(positionMs = c.currentPosition.coerceAtLeast(0))
            }
        } else if (!player.isPlaying) {
            ticker?.cancel()
            ticker = null
        }
    }

    private fun mediaItem(song: Item): MediaItem? {
        val api = app.api ?: return null
        val local = runCatching { app.downloads.localFile(song.id) }.getOrNull()
        val stream = if (local != null) SongStream(Uri.fromFile(local).toString(), transcoded = false)
        else songStream(api, song, deviceId(api.authorization))
        val art = runCatching { app.downloads.localArtwork(song.id) }.getOrNull()?.let(Uri::fromFile)
            ?: (posterUrl(api, song, 800) ?: song.albumId?.let { api.image(it, ImageKind.Primary, song.albumPrimaryTag, 800) })?.let(Uri::parse)
        val metadata = MediaMetadata.Builder()
            .setTitle(song.name)
            .setArtist(song.artists.joinToString(", ").ifEmpty { song.albumArtist })
            .setAlbumTitle(song.album)
            .setAlbumArtist(song.albumArtist)
            .setArtworkUri(art)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
        // The controller cannot send a URI in the item itself; the service reads it from here.
        val request = MediaItem.RequestMetadata.Builder()
            .setMediaUri(Uri.parse(stream.url))
            .setExtras(Bundle().apply {
                putBoolean(EXTRA_TRANSCODED, stream.transcoded)
                stream.mimeType?.let { putString(EXTRA_MIME, it) }
            })
            .build()
        return MediaItem.Builder().setMediaId(song.id).setMediaMetadata(metadata).setRequestMetadata(request).build()
    }
}

private fun RepeatMode.toPlayer() = when (this) {
    RepeatMode.Off -> Player.REPEAT_MODE_OFF
    RepeatMode.All -> Player.REPEAT_MODE_ALL
    RepeatMode.One -> Player.REPEAT_MODE_ONE
}

/** The device id as the server already knows it, read back from the Authorization header. */
internal fun deviceId(authorization: String): String =
    Regex("DeviceId=\"([^\"]*)\"").find(authorization)?.groupValues?.get(1).orEmpty()
