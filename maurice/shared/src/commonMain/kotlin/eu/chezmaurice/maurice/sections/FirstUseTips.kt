package eu.chezmaurice.maurice.sections

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import eu.chezmaurice.core.store.KeyValueStore
import eu.chezmaurice.maurice.composer.LocalMemberId
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import kotlinx.coroutines.delay

// A word of explanation the first time something shows (iOS `FirstUseTips`):
// a small bubble attached to it, once per member and per device, then never
// again. Asked for by the first people to use the app with Carnet inside it
// (December 2026): nothing said that the row of icons changes section, nor
// what the pipe with a number in a conversation's corner is.

enum class FirstUseTip(val id: String) {
    /** The row of sections, on the home screen. */
    Sections("sections"),
    /** Carnet's pipe and its count, in a conversation's header. */
    Pipe("pipe"),
    /** A room's one send button: who hears what is sent, and how Maurice is called. */
    Room("room");

    private fun key(member: String) = "tips.seen.$id.$member"
    fun seen(store: KeyValueStore, member: String) = store.get(key(member)) != null
    fun markSeen(store: KeyValueStore, member: String) = store.put(key(member), "1")
}

/** Where the tips are remembered as said: the device's own store. Null (the tests, Carnet alone): no tip. */
val LocalTipStore = staticCompositionLocalOf<KeyValueStore?> { null }

/**
 * Nothing covers the home screen: the question of consent to the AI providers
 * is answered or not asked, Settings are closed. A tip waits for it — one that
 * came out over the consent screen was counted as said and never read (iOS,
 * maurice-ios#4).
 */
val LocalHomeClear = compositionLocalOf { true }

/** The household on screen did not answer when last asked, while another one did (`SessionState.silentHouseholds`). */
val LocalHouseholdSilent = compositionLocalOf { false }

/**
 * A first-use tip attached to what is drawn just before it, in the same
 * box: shown once per member on this device, the first time [isActive]
 * holds — what the tip is about is on screen, and nothing is in its way.
 * [above]: over its anchor (the foot of the screen), else under it.
 */
@Composable
fun FirstUseTipBubble(tip: FirstUseTip, isActive: Boolean, above: Boolean) {
    val store = LocalTipStore.current ?: return
    val member = LocalMemberId.current.ifEmpty { return }
    val clear = LocalHomeClear.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(isActive, clear) {
        if (!isActive || !clear || tip.seen(store, member)) return@LaunchedEffect
        // Let the screen settle (a loader, a sheet leaving) first.
        delay(1_000)
        if (tip.seen(store, member)) return@LaunchedEffect
        // Said once, whether it is read to the end or not — counted when it shows, not before.
        tip.markSeen(store, member)
        shown = true
    }
    // Covered while it shows: it steps back, and is there again once the way is clear.
    if (!shown || !clear) return
    val theme = LocalMauriceTheme.current
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    Popup(popupPositionProvider = remember(above, gap) { TipPosition(above, gap) }, onDismissRequest = { shown = false }, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.padding(8.dp).shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).tipGlow(theme.isDark).width(290.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(L("tips.${tip.id}.title"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.ink)
            Text(L("tips.${tip.id}.body"), fontSize = 14.sp, lineHeight = 19.sp, color = theme.inkSoft)
            Text(
                L("tips.got_it"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = theme.ink,
                modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(8.dp)).clickable { shown = false }.padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

/** Centred on its anchor, over or under it, kept inside the window. */
private class TipPosition(private val above: Boolean, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.left + anchorBounds.width / 2 - popupContentSize.width / 2).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = if (above) anchorBounds.top - popupContentSize.height - gap else anchorBounds.bottom + gap
        return IntOffset(x, y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
    }
}

/**
 * The ground of a first-use tip: a pale blue, a shade lighter at the top,
 * whose brightness rises and falls slowly, like a breath — enough to say
 * "this is a word from the app", not enough to pull the eye from what it
 * points at. Nothing moves across it.
 */
@Composable
fun Modifier.tipGlow(dark: Boolean): Modifier {
    val top = if (dark) Color(0.16f, 0.26f, 0.42f) else Color(0.89f, 0.94f, 1.0f)
    val bottom = if (dark) Color(0.12f, 0.20f, 0.34f) else Color(0.82f, 0.89f, 0.98f)
    val breath by rememberInfiniteTransition().animateFloat(0f, if (dark) 0.07f else 0.38f, infiniteRepeatable(tween(2200), RepeatMode.Reverse))
    return background(Brush.verticalGradient(listOf(top, bottom))).background(Color.White.copy(alpha = breath))
}
