package meulab.cinelume.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.ui.components.Load
import kotlin.coroutines.cancellation.CancellationException

data class DetailData(
    /** The movie or episode itself, or the series when a series or season was opened. */
    val item: Item,
    val seasons: List<Item> = emptyList(),
    val episodes: List<Item> = emptyList(),
    val seasonId: String? = null,
    val similar: List<Item> = emptyList(),
) {
    val isShow get() = item.type == "Series"
    val next: Item? get() = nextEpisode(episodes)
    val seasonEpisodes: List<Item> get() = if (seasonId == null) episodes else episodes.filter { it.seasonId == seasonId }
}

class DetailViewModel(private val app: AppContainer, private val id: String) : ViewModel() {
    private val _state = MutableStateFlow<Load<DetailData>>(Load.Busy)
    val state: StateFlow<Load<DetailData>> = _state.asStateFlow()

    private val failures = Channel<Unit>(Channel.CONFLATED)
    /** One event per action the server did not accept. */
    val actionFailed = failures.receiveAsFlow()

    private var job: Job? = null
    private var chosenSeason: String? = null

    /** Also used to refresh: what is on screen stays there while reloading and if that fails. */
    fun load() {
        val api = app.api ?: return
        job?.cancel()
        if (_state.value !is Load.Ready) _state.value = Load.Busy
        job = viewModelScope.launch {
            try {
                _state.value = Load.Ready(fetch(api))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                app.sessionExpired(api)
            } catch (e: Exception) {
                if (_state.value !is Load.Ready) _state.value = Load.Failed(e)
            }
        }
    }

    private suspend fun fetch(api: JellyfinApi): DetailData {
        val opened = api.item(id)
        val seriesId = if (opened.type == "Season") opened.seriesId else opened.id.takeIf { opened.type == "Series" }
        val item = if (opened.type == "Season" && seriesId != null) api.item(seriesId) else opened
        val previous = (_state.value as? Load.Ready)?.value
        var data = DetailData(item, similar = previous?.similar.orEmpty())
        if (seriesId != null) {
            val seasons = api.seasons(seriesId)
            val episodes = api.episodes(seriesId)
            val chosen = chosenSeason ?: previous?.seasonId ?: opened.id.takeIf { opened.type == "Season" }
            data = data.copy(seasons = seasons, episodes = episodes, seasonId = pickSeason(seasons, chosen, nextEpisode(episodes)))
        }
        // Suggestions are optional: a failure here must not hide the title.
        val similar = try {
            api.similar(item.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException.Unauthorized) {
            throw e
        } catch (e: Exception) {
            data.similar
        }
        return data.copy(similar = similar)
    }

    fun selectSeason(seasonId: String) {
        val data = (_state.value as? Load.Ready)?.value ?: return
        chosenSeason = seasonId
        _state.value = Load.Ready(data.copy(seasonId = seasonId))
    }

    fun setPlayed(item: Item, played: Boolean) = act { it.setPlayed(item.id, played) }
    fun setFavorite(item: Item, favorite: Boolean) = act { it.setFavorite(item.id, favorite) }

    private fun act(call: suspend (JellyfinApi) -> Unit) {
        val api = app.api ?: return
        viewModelScope.launch {
            try {
                call(api)
                app.libraryChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                app.sessionExpired(api)
            } catch (e: Exception) {
                failures.trySend(Unit)
            }
        }
    }
}
