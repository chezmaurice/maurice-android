package eu.chezmaurice.maurice.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import eu.chezmaurice.core.model.ConversationEntry
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.MauriceThemeProvider
import eu.chezmaurice.ui.Strings
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The entry a conversation is held from, at the head of its thread, really
 * tapped: the card drawn inside it must not take the tap for itself (on iOS a
 * card that did not open still caught it, and nothing opened — maurice-ios
 * 42e9d37). An entry with no page of origin opens in Carnet at once.
 */
class HeldEntryCardTest {
    private fun tap(entry: ConversationEntry): List<String> {
        val opened = mutableListOf<String>()
        val uris = object : UriHandler { override fun openUri(uri: String) { opened += uri } }
        ImageComposeScene(width = 400, height = 400, density = Density(1f)) {
            CompositionLocalProvider(LocalUriHandler provides uris, LocalStrings provides Strings(emptyMap())) {
                MauriceThemeProvider("cream") { HeldEntryCard(entry, "https://maison.test", onRelease = {}) }
            }
        }.use { scene ->
            var t = 0L
            fun frame() { scene.render(t); t += 16_000_000L }
            frame()
            // Right in the card: it stands on the member's side, at the top.
            val at = Offset(300f, 60f)
            scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
            repeat(5) { frame() }
        }
        return opened
    }

    @Test fun aSeriesOpensInCarnetAtOnce() {
        val watchmen = ConversationEntry(ref = "series/en/watchmen", collection = "series", title = "Watchmen", webPath = "/en/series/watchmen")
        assertEquals(listOf("carnet://entry/series/en/watchmen"), tap(watchmen))
    }

    @Test fun anArticleAsksBeforeOpeningAnything() {
        val article = ConversationEntry(
            ref = "articles/fr/dune", collection = "articles", title = "Dune",
            url = "https://example.org/dune", site = "Example",
        )
        // The choice between the browser and Carnet comes up; nothing is opened behind the member's back.
        assertEquals(emptyList(), tap(article))
    }
}
