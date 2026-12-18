package eu.chezmaurice.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Where labels, lists and controls stop growing with the member's text size:
 * iOS's `TypeScale.chromeLimit`, its first accessibility size (a body of 28 pt
 * for 17). Past it the screens' fixed parts — a glyph in its box, a row of
 * several columns — no longer hold their text. Running text goes on growing.
 */
const val CHROME_TEXT_LIMIT = 1.65f

/**
 * The density at the text size the member chose in the system, without the
 * limit. Null where nothing was limited above. On Android the activity hands
 * it in: its own configuration is already held at the limit, sheets and menus
 * included.
 */
val LocalMemberTextDensity = staticCompositionLocalOf<Density?> { null }

/**
 * A device held in the hand (Android) rather than a window on a desk: the
 * body of a conversation is set larger there, as iOS sets it on iPhone and
 * iPad and not on the Mac.
 */
val LocalHandheld = staticCompositionLocalOf { false }

/** Holds what is drawn inside at [CHROME_TEXT_LIMIT], and keeps the member's own size for [RunningText]. */
@Composable
fun MemberTextSize(content: @Composable () -> Unit) {
    val here = LocalDensity.current
    val member = LocalMemberTextDensity.current ?: here
    val held = if (here.fontScale > CHROME_TEXT_LIMIT) Density(here.density, CHROME_TEXT_LIMIT) else here
    CompositionLocalProvider(LocalMemberTextDensity provides member, LocalDensity provides held, content = content)
}

/**
 * Text that wraps freely and is read at length — a reply, a note, a page of
 * the reader: it follows the member's text size past the limit of the rest,
 * as iOS's `TypeScale.scaled(_, unbounded: true)`.
 */
@Composable
fun RunningText(content: @Composable () -> Unit) {
    val here = LocalDensity.current
    val member = LocalMemberTextDensity.current
    if (member == null || member.fontScale <= here.fontScale) content()
    else CompositionLocalProvider(LocalDensity provides member, content = content)
}
