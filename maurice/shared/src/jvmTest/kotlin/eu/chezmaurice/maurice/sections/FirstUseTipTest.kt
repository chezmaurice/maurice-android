package eu.chezmaurice.maurice.sections

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import eu.chezmaurice.core.store.MemoryKeyValueStore
import eu.chezmaurice.maurice.composer.LocalMemberId
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.MauriceThemeProvider
import eu.chezmaurice.ui.Strings
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A first-use tip waits until nothing covers the home screen: one that came
 * out over the consent question was counted as said and never read
 * (maurice-ios#4).
 */
class FirstUseTipTest {
    @Test fun `a tip is not said while the home screen is covered`() {
        val store = MemoryKeyValueStore()
        var clear by mutableStateOf(false)
        ImageComposeScene(width = 400, height = 600, density = Density(1f)) {
            CompositionLocalProvider(
                LocalStrings provides Strings(emptyMap()), LocalTipStore provides store,
                LocalMemberId provides "u1", LocalHomeClear provides clear,
            ) {
                MauriceThemeProvider("cream") {
                    Box(Modifier.size(64.dp, 40.dp)) { FirstUseTipBubble(FirstUseTip.Sections, isActive = true, above = false) }
                }
            }
        }.use { scene ->
            var time = 0L
            fun wait(ms: Int) = repeat(ms / 50) { Thread.sleep(50); time += 50_000_000L; scene.render(time) }
            wait(1600)
            assertFalse(FirstUseTip.Sections.seen(store, "u1"), "covered: not counted as said")
            clear = true
            wait(500)
            assertFalse(FirstUseTip.Sections.seen(store, "u1"), "the screen settles first")
            wait(1200)
            assertTrue(FirstUseTip.Sections.seen(store, "u1"), "said once the way is clear")
        }
    }
}
