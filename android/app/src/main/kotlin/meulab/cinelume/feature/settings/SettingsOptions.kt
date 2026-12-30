package meulab.cinelume.feature.settings

import java.util.Locale

/** Bits per second; 0 is the original quality. */
val qualityOptions = listOf(0, 40_000_000, 20_000_000, 12_000_000, 8_000_000, 4_000_000, 2_000_000, 1_000_000)

/** Stored as the three-letter code Jellyfin puts on streams, paired with the tag used to name it. */
val languageOptions = listOf(
    "eng" to "en", "por" to "pt", "spa" to "es", "fra" to "fr", "deu" to "de", "ita" to "it",
    "jpn" to "ja", "kor" to "ko", "zho" to "zh", "rus" to "ru",
)

fun languageName(code: String, locale: Locale): String {
    val tag = languageOptions.firstOrNull { it.first == code }?.second ?: code
    return Locale.forLanguageTag(tag).getDisplayLanguage(locale)
        .ifEmpty { code }
        .replaceFirstChar { it.titlecase(locale) }
}

fun mbps(bitrate: Int, locale: Locale): String =
    if (bitrate % 1_000_000 == 0) (bitrate / 1_000_000).toString() else String.format(locale, "%.1f", bitrate / 1_000_000.0)

/** Names and licences of what ships inside the app. Proper nouns, so not translated. */
val openSourceNotices = listOf(
    "Cinelume (based on Labstream by Jonathan Lipworth)" to "GPL-3.0",
    "AndroidX: Activity, Compose, Core, DataStore, Lifecycle, Media3, Navigation, SplashScreen, WorkManager, XR" to "Apache-2.0",
    "Material Icons" to "Apache-2.0",
    "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache-2.0",
    "Coil" to "Apache-2.0",
    "OkHttp, Okio" to "Apache-2.0",
    "Cinema room (Android XR): movie theater interior by Comicaroid, modified" to "CC BY 4.0",
)
