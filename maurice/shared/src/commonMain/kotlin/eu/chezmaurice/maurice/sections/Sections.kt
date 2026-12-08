package eu.chezmaurice.maurice.sections

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import eu.chezmaurice.core.model.Household
import eu.chezmaurice.core.model.Member
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.maurice.chat.CarnetPipe
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.accessibilityLabel

// The app's sections (iOS `SectionShell`, 7 December 2026): Maurice's
// conversations and Carnet — the member's entries, what they read and keep —
// in one app, behind a row of icons at the foot of each section's home
// screen. Carnet was an app of its own until then.

enum class Section(val labelKey: String) {
    Chat("sections.chat"),
    Carnet("sections.carnet"),
}

/**
 * Carnet, as the app holds it. The Carnet module sits above this one, so the
 * app's launcher hands it in ([AppSections.carnet]); without one (a build
 * with no Carnet, the tests) the app is Maurice alone, as before.
 */
interface CarnetHost {
    /** The section's screens, for a signed-in member. [bar]: the row of sections, drawn at the foot of the list of entries. */
    @Composable
    fun Section(session: Session, household: Household, member: Member, actions: SectionActions, bar: @Composable () -> Unit)
    /** An entry of the garden, as the list names it (`<collection>/<locale>/<slug>`). */
    fun openEntry(ref: String)
    /** An entry another member shared, from a notification's tap: the entry, or the list if it is not there. */
    fun openSharedEntry(ref: String)
    /** The list may have changed elsewhere (a push about an entry). */
    fun entriesChanged()
}

/** What the Carnet section asks of the app around it. */
class SectionActions(
    /** Domain proposals the member has not seen: shown on the way to [openDomains]. */
    val proposals: Int = 0,
    /** The app's list of domains. */
    val openDomains: () -> Unit = {},
    /** The app's Settings, the same in every section. */
    val openSettings: () -> Unit = {},
    /** A conversation, opened in Maurice's section. */
    val openConversation: (String) -> Unit = {},
    /** A page shared to the app, talked over rather than kept: a new conversation with it (address, title). */
    val talkOver: (String, String?) -> Unit = { _, _ -> },
)

/** Which section is on screen. One per app: links and notifications set it from outside the composition. */
object AppSections {
    /** Carnet, when this app holds it. Set once, by the launcher, before anything is drawn. */
    var carnet: CarnetHost? = null

    var current by mutableStateOf(Section.Chat)

    /** Whether an entry can be opened in the app itself. */
    val holdsCarnet: Boolean get() = carnet != null

    /**
     * An entry of the garden, opened in the Carnet section: what
     * `carnet://entry/…` did when Carnet was another app. False when the app
     * holds no Carnet: the caller falls back on the entry's page.
     */
    fun openEntry(ref: String): Boolean {
        val host = carnet ?: return false
        if (ref.isEmpty()) return false
        current = Section.Carnet
        host.openEntry(ref)
        return true
    }

    /** An entry shared with the member, from a notification's tap. */
    fun openSharedEntry(ref: String) {
        val host = carnet ?: return
        current = Section.Carnet
        host.openSharedEntry(ref)
    }

    fun entriesChanged() { carnet?.entriesChanged() }
}

/**
 * Whether the section this is drawn in is the one on screen. Both sections
 * stay in the composition; the one behind must not take the back gesture.
 */
val LocalSectionShown = compositionLocalOf { true }

/**
 * One section of the app. Kept alive while another is shown: behind it,
 * not drawn, out of reach of touches and of the screen reader.
 */
@Composable
fun SectionPane(shown: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSectionShown provides shown) {
        Box(
            Modifier.fillMaxSize().zIndex(if (shown) 1f else 0f)
                .then(if (shown) Modifier else Modifier.drawWithContent { }.clearAndSetSemantics { })
                // Takes what its content leaves: a touch never falls through to the section behind.
                .pointerInput(Unit) { },
        ) { content() }
    }
}

/**
 * The row of icons at the foot of a section's home screen. Steps aside
 * while the keyboard is up. [proposals]: domain proposals not seen yet —
 * they are read from Carnet's menu, a dot on its icon says so.
 */
@Composable
fun SectionBar(proposals: Int = 0, dot: Color = LocalMauriceTheme.current.ink, modifier: Modifier = Modifier) {
    if (!AppSections.holdsCarnet) return
    if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) return
    val theme = LocalMauriceTheme.current
    Row(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
        for (section in Section.entries) {
            val on = AppSections.current == section
            val tint = if (on) theme.ink else theme.inkMute
            Box(
                Modifier.size(width = 64.dp, height = 40.dp).clip(CircleShape)
                    .background(if (on) theme.ink.copy(alpha = 0.07f) else Color.Transparent)
                    .clickable(role = Role.Tab) { AppSections.current = section }
                    .accessibilityLabel(L(section.labelKey)).semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                when (section) {
                    Section.Chat -> Icon(DomainGlyphs.of("bubble.left.and.bubble.right"), null, tint = tint, modifier = Modifier.size(22.dp))
                    Section.Carnet -> CarnetPipe(30.dp, tint)
                }
                if (section == Section.Carnet && proposals > 0) {
                    Box(Modifier.align(Alignment.TopEnd).offset(x = (-14).dp, y = 6.dp).size(8.dp).clip(CircleShape).background(dot))
                }
                // Said once, from Maurice's side: this row changes section, and the pipe is the carnet.
                if (section == Section.Carnet) FirstUseTipBubble(FirstUseTip.Sections, isActive = AppSections.current == Section.Chat, above = true)
            }
        }
    }
}

/** Called once an entry was opened in the Carnet section: a drawer it was opened from puts itself away. */
val LocalEntryOpened = compositionLocalOf<() -> Unit> { {} }

/**
 * Where an entry is opened from a conversation: the Carnet section when the
 * app holds it, else the Carnet app where it is installed (`carnet://entry/…`),
 * else its page in the member's garden.
 */
@Composable
fun rememberEntryOpener(): (ref: String?, webPath: String?) -> Unit {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val opened = LocalEntryOpened.current
    return { ref, webPath ->
        when {
            ref != null && AppSections.openEntry(ref) -> opened()
            !ref.isNullOrEmpty() && runCatching { uri.openUri("carnet://entry/$ref") }.isSuccess -> {}
            else -> webPath?.let { runCatching { uri.openUri(it) } }
        }
    }
}
