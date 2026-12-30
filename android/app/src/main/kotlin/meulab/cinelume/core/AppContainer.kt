package meulab.cinelume.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import meulab.cinelume.BuildConfig
import meulab.cinelume.feature.music.createMusicPlayer
import meulab.cinelume.feature.offline.createDownloads
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

sealed interface SessionState {
    data object Loading : SessionState
    /** [expired] is true when the server refused a saved session. */
    data class SignedOut(val expired: Boolean = false, val server: String = "") : SessionState
    data class SignedIn(val api: JellyfinApi) : SessionState
}

/** Hand-made dependency container; one per process, owned by CinelumeApp. */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val sessions = SessionStore(context)
    val settings = SettingsStore(context)
    val currentSettings: StateFlow<Settings> = settings.flow.stateIn(scope, SharingStarted.Eagerly, Settings())

    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()
    /** The signed-in API or null. Screens inside the shell can rely on it. */
    val api: JellyfinApi? get() = (_state.value as? SessionState.SignedIn)?.api

    /** Bumped when watched state, favourites or progress change, so lists know to reload. */
    private val _libraryRevision = MutableStateFlow(0)
    val libraryRevision: StateFlow<Int> = _libraryRevision.asStateFlow()
    fun libraryChanged() { _libraryRevision.value++ }

    val downloads: Downloads by lazy { createDownloads(this) }
    val music: MusicPlayer by lazy { createMusicPlayer(this) }

    private var identity: ClientIdentity? = null

    init {
        scope.launch {
            val saved = sessions.load()
            _state.value = if (saved == null) SessionState.SignedOut() else SessionState.SignedIn(JellyfinApi(saved, http, identity()))
        }
    }

    suspend fun identity(): ClientIdentity = identity ?: ClientIdentity(
        sessions.deviceId(), "${Build.MANUFACTURER} ${Build.MODEL}".trim(), BuildConfig.VERSION_NAME,
    ).also { identity = it }

    suspend fun authApi() = JellyfinAuthApi(http, identity())

    suspend fun signedIn(server: String, info: PublicServerInfo, result: AuthResult) {
        val session = Session(server, info.name ?: server, result.user.id, result.user.name, result.token)
        sessions.save(session)
        _state.value = SessionState.SignedIn(JellyfinApi(session, http, identity()))
    }

    /** User-initiated. The local credential goes away even if the server cannot be told. */
    suspend fun signOut() {
        val old = api
        music.stop()
        downloads.clear()
        sessions.clear()
        _state.value = SessionState.SignedOut()
        scope.launch { withTimeoutOrNull(5_000) { runCatching { old?.signOut() } } }
    }

    /** The server refused the token. Downloads stay on the device. */
    fun sessionExpired(from: JellyfinApi) {
        if (api !== from) return
        music.stop()
        _state.value = SessionState.SignedOut(expired = true, server = from.session.server)
        scope.launch { sessions.clear() }
    }
}
