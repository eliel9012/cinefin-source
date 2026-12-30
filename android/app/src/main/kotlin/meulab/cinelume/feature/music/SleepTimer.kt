package meulab.cinelume.feature.music

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Sleep {
    data class After(val minutes: Int) : Sleep
    data object EndOfTrack : Sleep
}

/** One per player. End of track is honoured by the playback service, which watches [mode]. */
class SleepTimer(private val scope: CoroutineScope, private val onExpired: () -> Unit) {
    private val _mode = MutableStateFlow<Sleep?>(null)
    val mode: StateFlow<Sleep?> = _mode
    private var job: Job? = null

    fun set(sleep: Sleep?) {
        job?.cancel()
        _mode.value = sleep
        if (sleep is Sleep.After) job = scope.launch {
            delay(sleep.minutes * 60_000L)
            _mode.value = null
            onExpired()
        }
    }
}
