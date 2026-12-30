package meulab.cinelume.feature.library

import kotlinx.coroutines.CancellationException
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.JellyfinApi

/** Like runCatching, but lets cancellation through and ends the session when the token is refused. */
internal suspend fun <T> attempt(app: AppContainer, api: JellyfinApi, block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is ApiException.Unauthorized) app.sessionExpired(api)
        Result.failure(e)
    }
