package meulab.cinelume.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsData by preferencesDataStore("settings")

/** One immutable snapshot of everything the person can change. */
data class Settings(
    /** Bits per second; 0 means no limit (original quality). */
    val maxBitrateWifi: Int = 0,
    val maxBitrateMobile: Int = 8_000_000,
    val autoPlayNext: Boolean = true,
    val skipIntroAutomatically: Boolean = false,
    /** ISO 639 code, or empty to follow the server. */
    val audioLanguage: String = "",
    val subtitleLanguage: String = "",
    val subtitlesOn: Boolean = false,
    val subtitleScale: Float = 1f,
    val downloadOnlyOnWifi: Boolean = true,
    /** Bits per second for downloads; 0 downloads the original file. */
    val downloadBitrate: Int = 0,
    val hiddenLibraries: Set<String> = emptySet(),
)

class SettingsStore(private val context: Context) {
    private object K {
        val wifi = intPreferencesKey("max_wifi"); val mobile = intPreferencesKey("max_mobile")
        val next = booleanPreferencesKey("auto_next"); val intro = booleanPreferencesKey("auto_intro")
        val audio = stringPreferencesKey("audio_lang"); val sub = stringPreferencesKey("sub_lang")
        val subsOn = booleanPreferencesKey("subs_on"); val subScale = floatPreferencesKey("sub_scale")
        val dlWifi = booleanPreferencesKey("dl_wifi"); val dlRate = intPreferencesKey("dl_rate")
        val hidden = stringSetPreferencesKey("hidden")
    }

    val flow: Flow<Settings> = context.settingsData.data.map(::read)

    suspend fun update(change: (Settings) -> Settings) {
        context.settingsData.edit { p ->
            val s = change(read(p))
            p[K.wifi] = s.maxBitrateWifi; p[K.mobile] = s.maxBitrateMobile
            p[K.next] = s.autoPlayNext; p[K.intro] = s.skipIntroAutomatically
            p[K.audio] = s.audioLanguage; p[K.sub] = s.subtitleLanguage
            p[K.subsOn] = s.subtitlesOn; p[K.subScale] = s.subtitleScale
            p[K.dlWifi] = s.downloadOnlyOnWifi; p[K.dlRate] = s.downloadBitrate
            p[K.hidden] = s.hiddenLibraries
        }
    }

    private fun read(p: androidx.datastore.preferences.core.Preferences): Settings {
        val d = Settings()
        return Settings(
            p[K.wifi] ?: d.maxBitrateWifi, p[K.mobile] ?: d.maxBitrateMobile,
            p[K.next] ?: d.autoPlayNext, p[K.intro] ?: d.skipIntroAutomatically,
            p[K.audio] ?: d.audioLanguage, p[K.sub] ?: d.subtitleLanguage,
            p[K.subsOn] ?: d.subtitlesOn, p[K.subScale] ?: d.subtitleScale,
            p[K.dlWifi] ?: d.downloadOnlyOnWifi, p[K.dlRate] ?: d.downloadBitrate,
            p[K.hidden] ?: d.hiddenLibraries,
        )
    }
}
