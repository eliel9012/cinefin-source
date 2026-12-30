package meulab.cinelume.feature.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.ItemsPage
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.ui.components.Load

/** Runs a request and turns its outcome into [Load], signing out when the token is refused. */
private suspend fun <T> AppContainer.load(api: JellyfinApi, block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (e: ApiException.Unauthorized) {
    sessionExpired(api)
    Load.Failed(e)
} catch (e: Exception) {
    Load.Failed(e)
}

/** One screenful of data with retry. */
class LoadViewModel<T>(private val app: AppContainer, private val api: JellyfinApi, private val block: suspend JellyfinApi.() -> T) : ViewModel() {
    private val _state = MutableStateFlow<Load<T>>(Load.Busy)
    val state: StateFlow<Load<T>> = _state

    init { reload() }

    fun reload() {
        _state.value = Load.Busy
        viewModelScope.launch { _state.value = app.load(api) { api.block() } }
    }
}

@Composable
fun <T> loadViewModel(app: AppContainer, api: JellyfinApi, key: String, block: suspend JellyfinApi.() -> T): LoadViewModel<T> =
    viewModel(key = "${api.session.server}|${api.session.userId}|$key") { LoadViewModel(app, api, block) }

enum class MusicTab { Artists, Albums, Songs, Playlists }

class MusicViewModel(private val app: AppContainer, private val api: JellyfinApi) : ViewModel() {
    var libraries by mutableStateOf<Load<List<Item>>>(Load.Busy)
        private set
    var tab by mutableStateOf(MusicTab.Albums)
    /** Null means every music library. */
    var library by mutableStateOf<String?>(null)
        private set
    var recent by mutableStateOf<List<Item>>(emptyList())
        private set
    var shuffling by mutableStateOf(false)
        private set
    var shuffleError by mutableStateOf<Throwable?>(null)

    private val pagers = HashMap<Pair<MusicTab, String?>, Pager>()

    init { reload() }

    fun reload() {
        libraries = Load.Busy
        pagers.clear()
        viewModelScope.launch {
            libraries = app.load(api) { api.libraries().filter { it.collectionType == "music" } }
            choose(library)
        }
    }

    fun choose(id: String?) {
        val all = (libraries as? Load.Ready)?.value ?: return
        if (all.isEmpty()) return
        // With a single library its id keeps other kinds of audio (audiobooks) out.
        library = id ?: all.singleOrNull()?.id
        val chosen = library
        viewModelScope.launch {
            val loaded = app.load(api) {
                api.items(
                    "parentId" to chosen, "includeItemTypes" to "MusicAlbum", "recursive" to true,
                    "sortBy" to "DateCreated", "sortOrder" to "Descending", "limit" to 16,
                ).items
            }
            // The shelf is an extra: its failure shows nothing, the grid below reports errors.
            if (library == chosen) recent = (loaded as? Load.Ready)?.value.orEmpty()
        }
    }

    fun pager(tab: MusicTab): Pager {
        val parent = library
        return pagers.getOrPut(tab to parent) {
            Pager(viewModelScope) { start, limit -> page(tab, parent, start, limit) }.also { it.more() }
        }
    }

    private suspend fun page(tab: MusicTab, parent: String?, start: Int, limit: Int): ItemsPage = try {
        fun query(type: String) = arrayOf(
            "includeItemTypes" to type, "recursive" to true, "sortBy" to "SortName",
            "startIndex" to start, "limit" to limit,
        )
        when (tab) {
            MusicTab.Artists -> api.albumArtists(parent, start, limit)
            MusicTab.Albums -> api.items("parentId" to parent, *query("MusicAlbum"))
            MusicTab.Songs -> api.items("parentId" to parent, *query("Audio"))
            // Playlists live outside the music libraries.
            MusicTab.Playlists -> api.items("mediaTypes" to "Audio", *query("Playlist"))
        }
    } catch (e: ApiException.Unauthorized) {
        app.sessionExpired(api)
        throw e
    }

    fun shuffleAll() {
        if (shuffling) return
        shuffling = true
        shuffleError = null
        viewModelScope.launch {
            val loaded = app.load(api) {
                api.items("parentId" to library, "includeItemTypes" to "Audio", "recursive" to true, "sortBy" to "Random", "limit" to 500).items
            }
            shuffling = false
            when (loaded) {
                is Load.Ready -> app.music.play(loaded.value, -1, shuffle = true)
                is Load.Failed -> shuffleError = loaded.error
                Load.Busy -> Unit
            }
        }
    }
}

/** Words of the song on screen. A song without lyrics is a normal answer, not an error. */
class LyricsViewModel(private val app: AppContainer) : ViewModel() {
    var lyrics by mutableStateOf<Load<LyricsText?>>(Load.Busy)
        private set
    private var songId: String? = null

    fun show(id: String, force: Boolean = false) {
        if (id == songId && !force) return
        songId = id
        val api = app.api ?: return
        lyrics = Load.Busy
        viewModelScope.launch {
            val loaded = app.load(api) {
                try {
                    lyricsText(api.lyrics(id))
                } catch (e: ApiException.Http) {
                    if (e.code != 404) throw e
                    null
                }
            }
            if (songId == id) lyrics = loaded
        }
    }
}
