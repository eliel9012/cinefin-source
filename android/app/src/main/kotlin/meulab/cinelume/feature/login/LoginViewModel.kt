package meulab.cinelume.feature.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.AuthResult
import meulab.cinelume.core.PublicServerInfo
import kotlin.coroutines.cancellation.CancellationException

enum class LoginStep { Address, Account, QuickConnect }

sealed interface LoginError {
    data object BadAddress : LoginError
    data object Unreachable : LoginError
    data object NotJellyfin : LoginError
    data object WrongPassword : LoginError
    data object QuickExpired : LoginError
    data class Server(val code: Int) : LoginError
    data object Generic : LoginError
}

data class LoginState(
    val step: LoginStep = LoginStep.Address,
    val server: String? = null,
    val info: PublicServerInfo? = null,
    val quickAvailable: Boolean = false,
    val quickCode: String? = null,
    val busy: Boolean = false,
    val error: LoginError? = null,
    val askCleartext: Boolean = false,
)

private fun Throwable.toLoginError() = when (this) {
    is ApiException.Unauthorized -> LoginError.WrongPassword
    is ApiException.Unreachable -> LoginError.Unreachable
    is ApiException.Http -> LoginError.Server(code)
    else -> LoginError.Generic
}

/** Lives as long as the activity, so [finish] must leave nothing secret behind. */
class LoginViewModel(private val app: AppContainer) : ViewModel() {
    var address by mutableStateOf("")
    var user by mutableStateOf("")
    var password by mutableStateOf("")

    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state.asStateFlow()

    private var job: Job? = null
    private var cleartextAccepted: String? = null

    fun connect() = run {
        val api = app.authApi()
        when (val found = findServer(address, api::publicInfo)) {
            is ServerLookup.Found -> {
                val quick = try {
                    api.quickConnectEnabled(found.server)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                _state.update { it.copy(step = LoginStep.Account, server = found.server, info = found.info, quickAvailable = quick) }
            }
            ServerLookup.BadAddress -> fail(LoginError.BadAddress)
            ServerLookup.Unreachable -> fail(LoginError.Unreachable)
            ServerLookup.NotJellyfin -> fail(LoginError.NotJellyfin)
        }
    }

    fun signIn() {
        val server = state.value.server ?: return
        if (user.isBlank() || state.value.busy) return
        if (needsCleartextConsent(server, cleartextAccepted)) {
            _state.update { it.copy(askCleartext = true) }
            return
        }
        val info = state.value.info ?: return
        run { finish(server, info, app.authApi().signIn(server, user.trim(), password)) }
    }

    fun acceptCleartext() {
        cleartextAccepted = state.value.server
        _state.update { it.copy(askCleartext = false) }
        signIn()
    }

    fun dismissCleartext() = _state.update { it.copy(askCleartext = false) }

    fun startQuickConnect() {
        val server = state.value.server ?: return
        val info = state.value.info ?: return
        _state.update { it.copy(step = LoginStep.QuickConnect, quickCode = null) }
        run {
            val api = app.authApi()
            val started = api.quickConnectStart(server)
            _state.update { it.copy(quickCode = started.code, busy = false) }
            when (val outcome = awaitQuickConnect { api.quickConnectPoll(server, started.secret) }) {
                QuickOutcome.Approved -> finish(server, info, api.quickConnectSignIn(server, started.secret))
                QuickOutcome.Expired -> _state.update { it.copy(quickCode = null, error = LoginError.QuickExpired) }
                is QuickOutcome.Failed -> _state.update { it.copy(quickCode = null, error = outcome.error.toLoginError()) }
            }
        }
    }

    /** Back one step, dropping whatever is in flight. */
    fun back() {
        job?.cancel()
        _state.update {
            val step = if (it.step == LoginStep.QuickConnect) LoginStep.Account else LoginStep.Address
            it.copy(step = step, quickCode = null, busy = false, error = null, askCleartext = false)
        }
        password = ""
    }

    private suspend fun finish(server: String, info: PublicServerInfo, result: AuthResult) {
        app.signedIn(server, info, result)
        password = ""
        _state.update { it.copy(step = LoginStep.Account, quickCode = null, error = null) }
    }

    private fun fail(error: LoginError) = _state.update { it.copy(error = error) }

    private fun run(block: suspend () -> Unit) {
        job?.cancel()
        _state.update { it.copy(busy = true, error = null) }
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(quickCode = null, error = e.toLoginError()) }
            }
            _state.update { it.copy(busy = false) }
        }
    }
}
