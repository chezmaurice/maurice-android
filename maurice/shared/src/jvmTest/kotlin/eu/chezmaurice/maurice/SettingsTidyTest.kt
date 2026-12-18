package eu.chezmaurice.maurice

import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.settings.OwnSession
import eu.chezmaurice.ui.Palettes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Settings regrouped (iOS `settings-tidy`, December 2026): what is left of the palettes, and the browser's sessions. */
class SettingsTidyTest {
    @Test fun `a stored palette that is gone still means light or dark`() {
        assertEquals("auto", Palettes.normalized("auto"))
        assertEquals("cream", Palettes.normalized("cream"))
        assertEquals("studio", Palettes.normalized("studio"))
        for (former in listOf("white", "bone", "ivory", "stone", "sage", "mist", "anything")) assertEquals("cream", Palettes.normalized(former))
        for (former in listOf("slate", "forest", "plum", "espresso")) assertEquals("studio", Palettes.normalized(former))
        assertTrue(Palettes.named("plum").isDark)
        assertFalse(Palettes.named("sage").isDark)
        assertEquals(Palettes.named("cream").bg, Palettes.named("sage").bg)
    }

    @Test fun `a session opened in a browser is told from a device that never said what it is`() {
        fun session(json: String) = MauriceJson.decodeFromString(OwnSession.serializer(), json)
        val browser = session("""{"id":"s1","created_at":"2026-12-18 10:00:00","browser":true}""")
        assertTrue(browser.browser)
        assertEquals("safari", browser.icon)
        val older = session("""{"id":"s2","created_at":"2026-12-18 10:00:00"}""")
        assertFalse(older.browser)
        assertEquals("questionmark.circle", older.icon)
    }
}
