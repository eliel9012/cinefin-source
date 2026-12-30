package meulab.cinelume.feature.login

import kotlinx.coroutines.delay
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.PublicServerInfo
import meulab.cinelume.core.QuickConnectState
import meulab.cinelume.core.ServerAddress
import kotlin.coroutines.cancellation.CancellationException

sealed interface ServerLookup {
    data class Found(val server: String, val info: PublicServerInfo) : ServerLookup
    data object BadAddress : ServerLookup
    data object Unreachable : ServerLookup
    data object NotJellyfin : ServerLookup
}

/** Tries every address the input can mean, in order, and accepts only a Jellyfin server. */
suspend fun findServer(input: String, publicInfo: suspend (String) -> PublicServerInfo): ServerLookup {
    val candidates = ServerAddress.candidates(input)
    if (candidates.isEmpty()) return ServerLookup.BadAddress
    var answered = false
    for (server in candidates) {
        try {
            val info = publicInfo(server)
            if (info.product?.contains("Jellyfin", ignoreCase = true) == true) return ServerLookup.Found(server, info)
            answered = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException.Unreachable) {
            // Nothing there: try the next form of the address.
        } catch (e: ApiException) {
            answered = true
        }
    }
    return if (answered) ServerLookup.NotJellyfin else ServerLookup.Unreachable
}

sealed interface QuickOutcome {
    data object Approved : QuickOutcome
    data object Expired : QuickOutcome
    data class Failed(val error: Throwable) : QuickOutcome
}

const val QUICK_POLL_MS = 3_000L
/** Jellyfin forgets a code after ten minutes. */
const val QUICK_ATTEMPTS = 200
private const val QUICK_TOLERATED_FAILURES = 5

/** Asks every three seconds until approved, forgotten by the server, or the network stays down. */
suspend fun awaitQuickConnect(poll: suspend () -> QuickConnectState): QuickOutcome {
    var failures = 0
    repeat(QUICK_ATTEMPTS) {
        delay(QUICK_POLL_MS)
        try {
            if (poll().authenticated) return QuickOutcome.Approved
            failures = 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException.Unreachable) {
            if (++failures >= QUICK_TOLERATED_FAILURES) return QuickOutcome.Failed(e)
        } catch (e: ApiException.Http) {
            return if (e.code == 404) QuickOutcome.Expired else QuickOutcome.Failed(e)
        } catch (e: ApiException) {
            return QuickOutcome.Failed(e)
        }
    }
    return QuickOutcome.Expired
}

/** A password may go to a plain http address only after the person accepted it for that address. */
fun needsCleartextConsent(server: String, accepted: String?): Boolean =
    ServerAddress.isCleartext(server) && server != accepted
