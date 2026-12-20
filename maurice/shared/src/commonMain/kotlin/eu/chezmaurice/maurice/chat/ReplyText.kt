package eu.chezmaurice.maurice.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.mikepenz.markdown.model.rememberMarkdownState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownPadding
import eu.chezmaurice.ui.LocalHandheld
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.RunningText
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.mikepenz.markdown.model.markdownAnnotator
import eu.chezmaurice.core.chat.MauriceMention
import org.intellij.markdown.MarkdownElementTypes

/**
 * A message's Markdown, drawn — the short version of `ReplyText.swift`.
 * Server image paths are made absolute; fenced `pasted` and `article` blocks
 * (what the member pasted or shared) read as quotes.
 */
@Composable
fun ReplyText(content: String, serverUrl: String, modifier: Modifier = Modifier, mention: androidx.compose.ui.graphics.Color? = null) {
    val theme = LocalMauriceTheme.current
    // The body of a conversation, as `kBodyFont` on iOS: 18 in the hand, and denser in a window.
    val handheld = LocalHandheld.current
    val size = if (handheld) 18f else 16f
    val body = TextStyle(fontSize = size.sp, lineHeight = (if (handheld) 27 else 24).sp, color = theme.ink)
    // The text read before stays on screen while the next is parsed: a reply being written would
    // otherwise be empty for the time of a frame at each fragment, and the thread jump with its height.
    val prepared = remember(content, serverUrl, mention != null) { prepare(content, serverUrl).let { if (mention != null) markMentions(it) else it } }
    // A mention is written as a link to nowhere, and drawn here as coloured words rather than as a link.
    val annotator = remember(mention) {
        if (mention == null) markdownAnnotator()
        else markdownAnnotator { content, child ->
            if (child.type != MarkdownElementTypes.INLINE_LINK) return@markdownAnnotator false
            val link = content.substring(child.startOffset, child.endOffset)
            if (!link.endsWith("]($MENTION_LINK)")) return@markdownAnnotator false
            withStyle(SpanStyle(color = mention, fontWeight = FontWeight.Medium)) { append(link.substring(1, link.length - MENTION_LINK.length - 3)) }
            true
        }
    }
    // A reply follows the member's text size past where the labels stop.
    RunningText {
        Markdown(
            markdownState = rememberMarkdownState(prepared, retainState = true),
            colors = markdownColor(text = theme.ink, codeBackground = theme.codeBg, inlineCodeBackground = theme.codeBg, dividerColor = theme.rule),
            typography = markdownTypography(
                text = body, paragraph = body,
                h1 = body.copy(fontSize = (if (handheld) 24 else 22).sp, lineHeight = (if (handheld) 32 else 30).sp),
                h2 = body.copy(fontSize = (if (handheld) 21 else 19).sp, lineHeight = (if (handheld) 29 else 26).sp),
                h3 = body.copy(fontSize = (if (handheld) 19 else 17).sp), h4 = body, h5 = body, h6 = body,
                quote = body.copy(color = theme.inkSoft), bullet = body, list = body, ordered = body,
                code = body.copy(fontSize = (if (handheld) 16 else 14).sp, color = theme.codeInk),
            ),
            // Two blocks are three quarters of the body apart, at the member's size, as `ReplyText.swift` sets them.
            padding = markdownPadding(block = with(LocalDensity.current) { (size * 0.375f).sp.toDp() }),
            imageTransformer = Coil3ImageTransformerImpl,
            annotator = annotator,
            modifier = modifier,
        )
    }
}

private val FENCE = Regex("""(?m)^(`{3,})(pasted|article)[ \t]*\n([\s\S]*?)\n\1[ \t]*$""")
private val SERVER_IMAGE = Regex("""\]\((/api/[^)\s]+)\)""")

internal fun prepare(content: String, serverUrl: String): String {
    val base = serverUrl.trimEnd('/')
    return content
        .replace(FENCE) { match -> match.groupValues[3].lines().joinToString("\n") { "> $it" } }
        .replace(SERVER_IMAGE) { "](" + base + it.groupValues[1] + ")" }
        .replace("![photo](pending)", "")
}

private const val MENTION_LINK = "maurice-mention:"

/**
 * [text] with each `@maurice` written as a link to [MENTION_LINK], which the
 * annotator draws in colour. A message holding code is left as it is: a
 * mention inside a code span would show its brackets.
 */
internal fun markMentions(text: String): String {
    if ('`' in text) return text
    val ranges = MauriceMention.ranges(text)
    if (ranges.isEmpty()) return text
    val out = StringBuilder()
    var from = 0
    for (r in ranges) {
        out.append(text, from, r.first).append('[').append(text, r.first, r.last + 1).append("](").append(MENTION_LINK).append(')')
        from = r.last + 1
    }
    return out.append(text, from, text.length).toString()
}
