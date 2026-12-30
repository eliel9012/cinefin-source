package meulab.cinelume.feature.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.JellyfinApi

/**
 * Reports for one playback, sent in order. [scope] outlives the player screen, so the final
 * position reaches the server after the person has left.
 */
class ReportSession(
    private val api: JellyfinApi,
    private val scope: CoroutineScope,
    val facts: ReportFacts,
    private val onUnauthorized: (JellyfinApi) -> Unit,
) {
    private val order = Mutex()
    private var started = false
    private var stopped = false

    fun start(positionMs: Long, tracks: TrackChoice) = enqueue {
        if (!started) started = attempt { api.reportStart(reportBody(facts, positionMs, false, tracks)) }
    }

    fun progress(positionMs: Long, paused: Boolean, tracks: TrackChoice, event: String = "timeupdate", done: (Boolean) -> Unit = {}) = enqueue {
        // A failed start is retried before any heartbeat.
        if (!started) started = attempt { api.reportStart(reportBody(facts, positionMs, paused, tracks)) }
        done(started && attempt { api.reportProgress(reportBody(facts, positionMs, paused, tracks, event)) })
    }

    /** Ends the report and, for a transcode, the server's encoder. [done] tells whether the position arrived. */
    fun stop(positionMs: Long, tracks: TrackChoice, done: (Boolean) -> Unit = {}): Job = scope.launch {
        order.withLock {
            if (stopped) return@withLock
            stopped = true
            val sent = attempt { api.reportStopped(reportBody(facts, positionMs, false, tracks)) }
            stopEncoding()
            done(sent)
        }
    }

    /** For a stream that was negotiated but never played. */
    fun abandon(): Job = scope.launch {
        order.withLock {
            if (stopped) return@withLock
            stopped = true
            stopEncoding()
        }
    }

    private suspend fun stopEncoding() {
        val id = facts.playSessionId ?: return
        if (facts.method == PlayMethod.Transcode) attempt { api.stopEncoding(id) }
    }

    private fun enqueue(block: suspend () -> Unit) {
        scope.launch { order.withLock { if (!stopped) block() } }
    }

    private suspend fun attempt(call: suspend () -> Unit): Boolean = try {
        call()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException.Unauthorized) {
        onUnauthorized(api)
        false
    } catch (e: Exception) {
        false
    }
}
