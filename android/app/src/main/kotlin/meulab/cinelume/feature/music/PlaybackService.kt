package meulab.cinelume.feature.music

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import meulab.cinelume.CinelumeApp
import meulab.cinelume.MainActivity
import meulab.cinelume.R
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.TICKS_PER_MS

/** Owns the ExoPlayer and the media session: notification, lock screen, headset and Bluetooth. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val app: AppContainer get() = (application as CinelumeApp).container
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val failures = FailureBudget()

    /** A song as reported: the API is kept so that "stopped" still goes out after a sign-out. */
    private data class Reported(val api: JellyfinApi, val id: String, val transcoded: Boolean)
    private class Report(val kind: ReportKind, val song: Reported, val positionMs: Long, val paused: Boolean)

    private val reports = Channel<Report>(Channel.UNLIMITED)
    private val tracker = ReportTracker<Reported> { kind, song, position, paused -> reports.trySend(Report(kind, song, position, paused)) }

    override fun onCreate() {
        super.onCreate()
        val container = app
        val http = ResolvingDataSource.Factory(OkHttpDataSource.Factory(container.http)) { spec ->
            val api = container.api
            // The credential only ever goes to the signed-in server.
            if (api != null && spec.uri.toString().startsWith(api.session.server + "/")) {
                spec.withAdditionalHeaders(mapOf("Authorization" to api.authorization))
            } else spec
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player).setCallback(callback).setSessionActivity(open).build()

        // One at a time and in order, outliving the service so the last "stopped" is delivered.
        container.scope.launch {
            for (report in reports) send(report)
        }
        scope.launch {
            while (isActive) {
                delay(10_000)
                if (player.isPlaying) report()
            }
        }
        scope.launch {
            (container.music as? MusicPlayerImpl)?.sleepTimer?.mode?.collect { player.pauseAtEndOfMediaItems = it == Sleep.EndOfTrack }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        tracker.update(null, 0, false)
        reports.close()
        scope.cancel()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        // Exported for the system and headsets; other apps have no business here.
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            if (allowed(controller)) super.onConnect(session, controller)
            else MediaSession.ConnectionResult.reject()

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(
            // Only the app chooses what is loaded: the credential goes with the request.
            if (controller.packageName == packageName) mediaItems.map(::playable) else emptyList(),
        )
    }

    private fun allowed(controller: MediaSession.ControllerInfo) =
        controller.packageName == packageName || controller.isTrusted ||
            // Before Android 9 the system cannot say who sent a headset button.
            (Build.VERSION.SDK_INT < 28 && controller.packageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME)

    private fun playable(item: MediaItem): MediaItem = item.buildUpon()
        .setUri(item.requestMetadata.mediaUri)
        .setMimeType(item.requestMetadata.extras?.getString(EXTRA_MIME))
        .build()

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            // The next song (or the same one, repeating) starts: close the report of the old one.
            if (old.mediaItem?.mediaId != new.mediaItem?.mediaId || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                tracker.finished(old.positionMs)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                )
            ) report()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                (app.music as? MusicPlayerImpl)?.sleepTimer?.set(null)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures.succeeded()
        }

        override fun onTracksChanged(tracks: Tracks) {
            // A codec the device cannot decode plays as silence instead of failing.
            if (tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) {
                if (!retryTranscoded()) failed()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val status = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            if (status == 401) {
                app.api?.let(app::sessionExpired)
                return
            }
            // 3xxx are container problems and 4xxx decoder problems: the server can convert those.
            if (error.errorCode in 3000..4999 && retryTranscoded()) return
            failed()
        }
    }

    private fun retryTranscoded(): Boolean {
        val item = player.currentMediaItem ?: return false
        val api = app.api ?: return false
        if (item.requestMetadata.extras?.getBoolean(EXTRA_TRANSCODED) == true) return false
        if (item.requestMetadata.mediaUri?.scheme == "file") return false
        val stream = songStream(api, Item(item.mediaId), deviceId(api.authorization), forceTranscode = true)
        val request = item.requestMetadata.buildUpon()
            .setMediaUri(Uri.parse(stream.url))
            .setExtras(Bundle().apply {
                putBoolean(EXTRA_TRANSCODED, true)
                putString(EXTRA_MIME, stream.mimeType)
            })
            .build()
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        player.replaceMediaItem(index, playable(item.buildUpon().setRequestMetadata(request).build()))
        player.seekTo(index, position)
        player.prepare()
        return true
    }

    private fun failed() {
        Toast.makeText(this, R.string.music_song_failed, Toast.LENGTH_SHORT).show()
        if (failures.failed() && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
        } else {
            failures.succeeded()
            player.pause()
        }
    }

    private fun report() {
        val item = player.currentMediaItem
        val active = item != null && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
        val api = app.api
        val song = if (active && api != null) {
            Reported(api, item.mediaId, item.requestMetadata.extras?.getBoolean(EXTRA_TRANSCODED) == true)
        } else null
        // Nothing is "started" until it has actually been asked to play.
        if (song != null && !player.playWhenReady && player.currentPosition == 0L) return
        tracker.update(song, player.currentPosition.coerceAtLeast(0), !player.playWhenReady)
    }

    private suspend fun send(report: Report) {
        val api = report.song.api
        val body = buildJsonObject {
            put("ItemId", report.song.id)
            put("MediaSourceId", report.song.id)
            put("PositionTicks", report.positionMs * TICKS_PER_MS)
            put("IsPaused", report.paused)
            put("CanSeek", true)
            put("PlayMethod", if (report.song.transcoded) "Transcode" else "DirectStream")
        }
        try {
            when (report.kind) {
                ReportKind.Start -> api.reportStart(body)
                ReportKind.Progress -> api.reportProgress(body)
                ReportKind.Stopped -> api.reportStopped(body)
            }
        } catch (_: ApiException.Unauthorized) {
            app.sessionExpired(api)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or a passing server error; playback does not depend on reporting.
        }
    }
}
