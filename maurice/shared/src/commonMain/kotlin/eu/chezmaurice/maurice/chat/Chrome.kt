package eu.chezmaurice.maurice.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import eu.chezmaurice.ui.LocalMauriceTheme

// The app's chrome, as on iOS: no bar. Round controls and capsules set on the
// page itself (iOS `glassControl`), at the head of a conversation and at the
// foot of the list of conversations.

/** The size of a control of the chrome: a comfortable touch target. */
val CONTROL = 44.dp

/** The ground of a control: a surface a shade off the page, with a hairline. */
@Composable
fun Modifier.control(): Modifier {
    val theme = LocalMauriceTheme.current
    return clip(CircleShape).background(theme.surface).border(0.5.dp, theme.ruleHard, CircleShape)
}

/** A round control holding one glyph. [content] sits over it: a dot, a badge. */
@Composable
fun RoundControl(
    icon: ImageVector, label: String?, modifier: Modifier = Modifier, size: Dp = CONTROL,
    content: @Composable () -> Unit = {}, onClick: () -> Unit,
) {
    val theme = LocalMauriceTheme.current
    Box(modifier.size(size).control().clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = theme.inkSoft, modifier = Modifier.size(size * 0.46f))
        content()
    }
}

/** Several controls in one capsule: the actions of a conversation. */
@Composable
fun ControlCapsule(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.height(CONTROL).control(), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * The head of a sheet, as iOS's inline bar: its title in the middle, Done on
 * the left in ink — or, on a page pushed inside the sheet, the way back.
 */
@Composable
fun SheetHeader(title: String, onDone: () -> Unit, onBack: (() -> Unit)? = null, doneLabel: String = eu.chezmaurice.ui.L("common.done"), trailing: @Composable () -> Unit = {}) {
    val theme = LocalMauriceTheme.current
    Box(Modifier.fillMaxWidth().height(CONTROL).padding(horizontal = 8.dp)) {
        if (onBack != null) Box(Modifier.align(Alignment.CenterStart).size(CONTROL).clip(CircleShape).clickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(eu.chezmaurice.ui.DomainGlyphs.of("chevron.left"), eu.chezmaurice.ui.L("common.cancel"), tint = theme.ink, modifier = Modifier.size(20.dp))
        } else androidx.compose.material3.Text(
            doneLabel, fontSize = 16.sp, color = theme.ink,
            modifier = Modifier.align(Alignment.CenterStart).clip(CircleShape).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 12.dp, vertical = 10.dp),
        )
        androidx.compose.material3.Text(
            title, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = theme.ink, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(horizontal = 76.dp),
        )
        Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}
