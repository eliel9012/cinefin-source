package meulab.cinelume.feature.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.MediaSource
import meulab.cinelume.core.MediaStream
import meulab.cinelume.core.SessionState
import meulab.cinelume.core.Settings
import meulab.cinelume.core.ApiException
import meulab.cinelume.feature.offline.offlineSubtitles
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The server has nothing this device can play, or refused the request. */
class PlaybackRefused(val reason: String?) : Exception("playback refused")

data class PlaybackState(
    val loading: Boolean = true,
    val error: Throwable? = null,
    val item: Item? = null,
    val source: MediaSource? = null,
    val method: PlayMethod? = null,
    val tracks: TrackChoice = TrackChoice(null, -1),
    /** Bits per second picked in the player, 0 for original; null follows the settings. */
    val quality: Int? = null,
    val speed: Float = 1f,
    val ended: Boolean = false,
    /** Playing a downloaded file. */
    val local: Boolean = false,
    val settings: Settings = Settings(),
)

/**
 * Owns the player and the server session for video, without any UI. Call from the main thread and
 * call [release] when done. [startMs] below zero resumes from the saved position.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackController(
    private val app: AppContainer,
    itemId: String,
    startMs: Long = -1,
    private val preferOffline: Boolean = false,
) {
    var itemId: String = itemId
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val context: Context = app.context
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var api: JellyfinApi? = app.api
    private val exo: ExoPlayer = buildPlayer()
    val player: Player get() = exo
    private val session: MediaSession = MediaSession.Builder(context, exo).setId("video-${ids.incrementAndGet()}").build()

    private var report: ReportSession? = null
    private var load: Job? = null
    private var requestedStart = startMs
    /** Where to go while nothing is loaded yet. */
    private var pendingPosition = 0L
    private var triedTranscode = false
    private var started = false
    private var released = false

    init {
        app.music.stop()
        exo.addListener(Listener())
        scope.launch {
            // Signing out or an expired session must silence the player.
            app.state.collect { if (it is SessionState.SignedOut) release() }
        }
        scope.launch {
            while (isActive) {
                delay(10_000)
                if (exo.playWhenReady && exo.playbackState == Player.STATE_READY) heartbeat()
            }
        }
        exo.playWhenReady = true
        open(startMs)
    }

    /** Stops what is playing and opens another item in the same player. */
    fun playItem(id: String, startMs: Long = 0) {
        finish()
        itemId = id
        triedTranscode = false
        requestedStart = startMs
        _state.update { PlaybackState(quality = it.quality, speed = it.speed, settings = it.settings) }
        exo.stop()
        exo.clearMediaItems()
        exo.playWhenReady = true
        open(startMs)
    }

    fun retry() {
        if (released) return
        triedTranscode = false
        val at = if (_state.value.item == null) requestedStart else position()
        _state.update { it.copy(error = null, loading = true) }
        exo.playWhenReady = true
        open(at)
    }

    fun position(): Long = if (exo.currentMediaItem != null && !_state.value.loading) exo.currentPosition else pendingPosition

    fun selectAudio(index: Int) {
        val s = _state.value
        if (index == s.tracks.audio) return
        _state.update { it.copy(tracks = it.tracks.copy(audio = index)) }
        // A transcode carries one audio track; so does a track this device cannot decode.
        if (s.method == PlayMethod.Transcode || !applyTracks()) open(position())
        else heartbeat("audiotrackchange")
    }

    /** -1 turns subtitles off. */
    fun selectSubtitle(index: Int) {
        val s = _state.value
        if (index == s.tracks.subtitle) return
        val reopen = !s.local && subtitleNeedsReopen(s.source, s.tracks.subtitle, index, s.method)
        _state.update { it.copy(tracks = it.tracks.copy(subtitle = index)) }
        if (reopen || !applyTracks()) open(position()) else heartbeat("subtitletrackchange")
    }

    fun setQuality(bitsPerSecond: Int) {
        if (_state.value.local || _state.value.quality == bitsPerSecond) return
        _state.update { it.copy(quality = bitsPerSecond) }
        open(position())
    }

    fun setSpeed(speed: Float) {
        exo.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    fun release() {
        if (released) return
        released = true
        finish()
        session.release()
        exo.release()
        scope.cancel()
    }

    private fun open(startAt: Long) {
        load?.cancel()
        pendingPosition = startAt.coerceAtLeast(0)
        load = scope.launch {
            try {
                negotiate(startAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                api?.let(app::sessionExpired)
                fail(e)
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    private suspend fun negotiate(startAt: Long) {
        val settings = app.settings.flow.first()
        val previous = _state.value
        val entry = app.downloads.entries.value.firstOrNull { it.item.id == itemId }
        val file = app.downloads.localFile(itemId)
        val api = app.api ?: api
        this.api = api
        var fromDevice = false
        val item = previous.item?.takeIf { it.id == itemId }
            ?: if (file != null) {
                // The server's copy is fresher; the one saved with the download works offline,
                // so it is not waited for when the person asked for offline or the server is slow.
                (if (preferOffline && entry != null) null else withTimeoutOrNull(SERVER_PATIENCE_MS) { runCatchingNetwork { api?.item(itemId) } })
                    ?: entry?.item.also { fromDevice = true }
            } else {
                api?.item(itemId)
            }
            ?: throw PlaybackRefused(null)
        // A position the server has not heard of, or an old saved item, loses to the one on the device.
        val onDevice = entry?.takeIf { file != null && (it.positionPending || fromDevice) }?.localPositionMs
        val start = startPosition(startAt, onDevice, item.resumeMs, item.runtimeMs)
        pendingPosition = start

        if (file != null) {
            val subtitles = app.downloads.offlineSubtitles(itemId).mapNotNull { f -> sidecarIndex(f.name)?.let { it to f } }.toMap()
            val source = (entry?.item?.mediaSources?.firstOrNull() ?: item.mediaSources.firstOrNull())?.let { original ->
                // A smaller copy has a different size from the original and carries one audio track.
                val transcoded = original.size != null && original.size != file.length()
                localSource(original, subtitles.keys, transcoded)
            }
            val tracks = if (previous.item?.id == itemId) previous.tracks else chooseTracks(source, settings)
            val facts = ReportFacts(itemId, source?.id ?: itemId, null, PlayMethod.DirectPlay)
            _state.update { it.copy(item = item, source = source, method = PlayMethod.DirectPlay, tracks = tracks, local = true, settings = settings) }
            swap(localItem(item, file, source, subtitles), facts, start)
            return
        }
        // Without a file the route's offline flag cannot be honoured.
        if (api == null || (preferOffline && !isOnline())) throw PlaybackRefused(null)

        val knownSource = previous.source?.takeIf { previous.item?.id == itemId } ?: item.mediaSources.firstOrNull()
        val tracks = if (previous.item?.id == itemId && previous.source != null) previous.tracks else chooseTracks(knownSource, settings)
        val metered = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        val bitrate = maxBitrate(settings, metered, previous.quality)
        val device = withContext(Dispatchers.Default) { capabilities(context) }
        val info = api.playbackInfo(
            itemId,
            playbackInfoBody(
                api.session.userId, buildDeviceProfile(device, bitrate), knownSource?.id,
                bitrate, start, tracks, triedTranscode,
            ),
        )
        val source = chooseSource(info.sources, itemId) ?: throw PlaybackRefused(info.errorCode)
        val method = playMethod(source, triedTranscode) ?: throw PlaybackRefused(info.errorCode)
        val url = when (method) {
            PlayMethod.Transcode -> cleanStreamUrl(api.resolve(source.transcodingUrl.orEmpty()))
            else -> api.url(
                "Videos/$itemId/stream", "static" to true, "mediaSourceId" to source.id,
                "playSessionId" to info.playSessionId, "liveStreamId" to source.liveStreamId,
            ).toString()
        }
        val facts = ReportFacts(itemId, source.id ?: itemId, info.playSessionId, method, source.liveStreamId)
        _state.update { it.copy(item = item, source = source, method = method, tracks = tracks, local = false, settings = settings) }
        swap(remoteItem(api, item, source, url, method), facts, start)
    }

    /** Ends the old server session and puts the new stream where the old one was. */
    private fun swap(media: MediaItem, facts: ReportFacts, startAt: Long) {
        // The old stream kept playing while the server answered.
        val at = if (started && exo.currentMediaItem != null) exo.currentPosition else startAt
        endReport(at)
        started = false
        report = api?.let { ReportSession(it, app.scope, facts, app::sessionExpired) }
        pendingPosition = at
        // A fresh decoder: some keep parts of the old picture when the size changes on a quality switch.
        exo.stop()
        exo.setMediaItem(media, at)
        exo.setPlaybackSpeed(_state.value.speed)
        applyTracks()
        exo.prepare()
        _state.update { it.copy(loading = false, error = null, ended = false) }
    }

    private fun localItem(item: Item, file: File, source: MediaSource?, subtitles: Map<Int, File>) = MediaItem.Builder()
        .setMediaId(item.id)
        .setUri(Uri.fromFile(file))
        .setSubtitleConfigurations(
            subtitles.map { (index, srt) ->
                val stream = source?.streams?.firstOrNull { it.index == index }
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(srt))
                    .setId("$SIDELOADED$index")
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(stream?.language)
                    .setSelectionFlags(if (stream?.isForced == true) C.SELECTION_FLAG_FORCED else 0)
                    .build()
            },
        )
        .setMediaMetadata(metadata(item, app.downloads.localArtwork(item.id)?.let(Uri::fromFile)))
        .build()

    private fun remoteItem(api: JellyfinApi, item: Item, source: MediaSource, url: String, method: PlayMethod): MediaItem {
        val subtitles = source.streams.filter { it.type == "Subtitle" && it.deliveryMethod == "External" && it.deliveryUrl != null }
            .mapNotNull { s ->
                val mime = subtitleMime(s) ?: return@mapNotNull null
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(cleanStreamUrl(api.resolve(s.deliveryUrl.orEmpty()))))
                    .setId("$SIDELOADED${s.index}")
                    .setMimeType(mime)
                    .setLanguage(s.language)
                    .setSelectionFlags(if (s.isForced) C.SELECTION_FLAG_FORCED else 0)
                    .build()
            }
        val art = item.imageTags["Primary"]?.let { Uri.parse(api.image(item.id, ImageKind.Primary, it, 600)) }
        return MediaItem.Builder()
            .setMediaId(item.id)
            .setUri(url)
            .apply { if (method == PlayMethod.Transcode) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(subtitles)
            .setMediaMetadata(metadata(item, art))
            .build()
    }

    /** The URL path extension says what the server converts to. */
    private fun subtitleMime(stream: MediaStream): String? {
        val path = stream.deliveryUrl.orEmpty().substringBefore('?').lowercase()
        return when (path.substringAfterLast('.')) {
            "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
            "vtt", "webvtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "ttml" -> MimeTypes.APPLICATION_TTML
            else -> null
        }
    }

    private fun metadata(item: Item, artwork: Uri?) = MediaMetadata.Builder()
        .setTitle(item.name)
        .setArtist(item.seriesName)
        .setArtworkUri(artwork)
        .build()

    /** False when the wanted track exists in the player but cannot be used, so a new stream is needed. */
    private fun applyTracks(): Boolean {
        val s = _state.value
        val groups = exo.currentTracks.groups
        var params = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
        var usable = true
        if (s.method != PlayMethod.Transcode) {
            val wanted = s.tracks.audio?.let { embeddedOrdinal(s.source, "Audio", it) }
            val group = wanted?.let { groups.filter { g -> g.type == C.TRACK_TYPE_AUDIO }.getOrNull(it) }
            if (group != null) {
                if (group.isSupported) params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)) else usable = false
            }
        }
        val burned = isBurnedIn(s.source, s.tracks.subtitle, s.method)
        val off = s.tracks.subtitle < 0 || burned
        params = params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, off)
        if (!off) {
            val text = groups.filter { it.type == C.TRACK_TYPE_TEXT }
            val sideloaded = text.firstOrNull { sideloadedIndex(it) == s.tracks.subtitle }
            val group = sideloaded ?: embeddedOrdinal(s.source, "Subtitle", s.tracks.subtitle)
                ?.let { text.filter { g -> sideloadedIndex(g) == null }.getOrNull(it) }
            if (group != null) params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }
        exo.trackSelectionParameters = params.build()
        return usable
    }

    private fun sideloadedIndex(group: Tracks.Group): Int? =
        group.getTrackFormat(0).id?.substringAfterLast(SIDELOADED, "")?.toIntOrNull()

    private fun heartbeat(event: String = "timeupdate") {
        val s = _state.value
        if (!started || s.loading) return
        val at = exo.currentPosition
        val id = itemId
        val local = s.local
        val app = app
        val session = report
        if (session == null) {
            if (local) app.downloads.savePosition(id, at, false)
        } else {
            session.progress(at, !exo.playWhenReady, s.tracks, event) { sent ->
                if (local) app.downloads.savePosition(id, at, sent)
            }
        }
    }

    private fun endReport(positionMs: Long) {
        val session = report
        report = null
        val s = _state.value
        if (!started) {
            session?.abandon()
            return
        }
        val id = session?.facts?.itemId ?: s.item?.id ?: return
        val local = s.local
        if (local) app.downloads.savePosition(id, positionMs, false)
        if (session == null) return
        val app = app
        session.stop(positionMs, s.tracks) { sent ->
            if (local && sent) app.downloads.savePosition(id, positionMs, true)
            app.libraryChanged()
        }
    }

    private fun finish() {
        load?.cancel()
        endReport(if (exo.currentMediaItem != null) exo.currentPosition else pendingPosition)
        started = false
    }

    private fun fail(error: Throwable) {
        // Keep the old stream's report honest before showing the error.
        endReport(position())
        started = false
        exo.stop()
        _state.update { it.copy(loading = false, error = error) }
    }

    private fun recover(error: PlaybackException) {
        val s = _state.value
        val http = error.cause as? HttpDataSource.InvalidResponseCodeException
        if (http?.responseCode == 401) {
            api?.let(app::sessionExpired)
            fail(ApiException.Unauthorized())
        } else if (isDecodeFailure(error.errorCode) && s.method != PlayMethod.Transcode && !s.local && !triedTranscode) {
            transcodeInstead()
        } else {
            fail(error)
        }
    }

    private fun transcodeInstead() {
        triedTranscode = true
        val at = exo.currentPosition.takeIf { it > 0 } ?: pendingPosition
        endReport(at)
        started = false
        exo.stop()
        _state.update { it.copy(loading = true, error = null) }
        open(at)
    }

    private fun isOnline() = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    private fun buildPlayer(): ExoPlayer {
        val server = api?.session?.server?.toHttpUrlOrNull()
        val client = app.http.newBuilder()
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val auth = app.api?.authorization
                // Only the signed-in server ever sees the token.
                val ours = server != null && request.url.host == server.host && request.url.port == server.port && request.url.scheme == server.scheme
                chain.proceed(if (ours && auth != null) request.newBuilder().header("Authorization", auth).build() else request)
            }
            .build()
        val data = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        return ExoPlayer.Builder(context, DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(data))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    private suspend fun <T> runCatchingNetwork(call: suspend () -> T): T? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException.Unauthorized) {
        throw e
    } catch (e: ApiException) {
        null
    }

    private inner class Listener : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val s = _state.value
            if (s.loading || s.error != null) return
            if (playbackState == Player.STATE_READY && !started) {
                started = true
                report?.start(exo.currentPosition, s.tracks)
            } else if (playbackState == Player.STATE_ENDED) {
                endReport(exo.duration.takeIf { it != C.TIME_UNSET } ?: exo.currentPosition)
                started = false
                _state.update { it.copy(ended = true) }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            heartbeat(if (playWhenReady) "unpause" else "pause")
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            val s = _state.value
            // Seeking back after the end starts a new report.
            if (s.ended) {
                _state.update { it.copy(ended = false) }
                report = api?.let { a -> ReportSession(a, app.scope, ReportFacts(itemId, s.source?.id ?: itemId, null, s.method ?: PlayMethod.DirectPlay), app::sessionExpired) }
            }
            heartbeat()
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (tracks.isEmpty) return
            val s = _state.value
            val broken = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO).any {
                tracks.containsType(it) && !tracks.isTypeSupported(it, true)
            }
            // Unsupported tracks raise no error: the picture or sound would simply be missing.
            if (broken && s.method != PlayMethod.Transcode && !s.local && !triedTranscode) transcodeInstead()
            else applyTracks()
        }

        override fun onPlayerError(error: PlaybackException) = recover(error)
    }

    private companion object {
        const val SIDELOADED = "sub:"
        const val SERVER_PATIENCE_MS = 3_000L
        val ids = AtomicInteger()
        @Volatile var cached: DeviceCapabilities? = null
        fun capabilities(context: Context) = cached ?: readDeviceCapabilities(context).also { cached = it }
    }
}
