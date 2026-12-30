package meulab.cinelume.settings

import meulab.cinelume.feature.settings.languageName
import meulab.cinelume.feature.settings.languageOptions
import meulab.cinelume.feature.settings.mbps
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class SettingsOptionsTest {
    @Test fun `every stored code is the iso3 of its tag`() =
        languageOptions.forEach { (code, tag) -> assertEquals(code, Locale.forLanguageTag(tag).isO3Language) }

    @Test fun `names follow the display language`() {
        assertEquals("Japanese", languageName("jpn", Locale.ENGLISH))
        assertEquals("Inglês", languageName("eng", Locale.forLanguageTag("pt-BR")))
    }

    @Test fun `bitrates print without a useless decimal`() {
        assertEquals("8", mbps(8_000_000, Locale.US))
        assertEquals("1,5", mbps(1_500_000, Locale.GERMANY))
    }
}
