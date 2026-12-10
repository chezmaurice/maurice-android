package eu.chezmaurice.maurice.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.chat.ChatController
import eu.chezmaurice.core.chat.ChatState
import eu.chezmaurice.core.chat.ConversationUsage
import eu.chezmaurice.core.chat.UsageFormat
import eu.chezmaurice.core.chat.saved
import eu.chezmaurice.maurice.consent.LocalAppLanguage
import eu.chezmaurice.core.model.Member
import eu.chezmaurice.core.model.canRemoveOthers
import eu.chezmaurice.core.model.formatServerDate
import eu.chezmaurice.maurice.absoluteUrl
import eu.chezmaurice.ui.Avatar
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import androidx.compose.runtime.collectAsState
import eu.chezmaurice.maurice.domains.LocalDomains
import kotlinx.coroutines.launch

/**
 * The conversation's details — `ConversationDetailsSheet`: Done, its title
 * and Save in the head; then, in grouped rows, its title, who it is with, the
 * domain it is filed under (alone with Maurice), the people of a room,
 * leaving the room.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(state: ChatState, me: Member, serverUrl: String, controller: ChatController, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val conversation = state.active ?: return
    val room = state.participants.size > 1
    var title by remember(conversation.id) { mutableStateOf(conversation.title.orEmpty()) }
    val scope = rememberCoroutineScope()
    val rows = LocalDomains.current?.state?.collectAsState()?.value?.rows.orEmpty()
    val ownDomains = rows.filter { it.isDomainOf(me.id) }
    // Only its creator may rename a conversation (the server says 404 to others).
    val mine = conversation.userId == null || conversation.userId == me.id
    val changed = mine && title.isNotBlank() && title.trim() != conversation.title.orEmpty()
    fun save() { if (changed) { controller.rename(conversation.id, title.trim()); onDismiss() } }

    FormSheet(conversation.title ?: L("sidebar.new_conversation"), onDismiss, action = if (mine) L("common.save") else null, actionEnabled = changed, onAction = ::save) {
        FormSection(L("chat.title_field")) {
            row {
                if (mine) FormField(title, L("chat.title_placeholder"), singleLine = true, onDone = ::save) { title = it }
                else Text(conversation.title ?: L("sidebar.new_conversation"), fontSize = 16.sp, color = theme.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
            }
        }

        FormSection(L("chat.details")) {
            row { InfoRow(L("chat.details.with"), rows.firstOrNull { it.id == conversation.mauriceId }?.name ?: L("details.everyday")) }
            formatServerDate(conversation.createdAt)?.let { row { InfoRow(L("chat.details.created"), it) } }
            formatServerDate(conversation.lastMessageAt ?: conversation.updatedAt)?.let { row { InfoRow(L("chat.details.last_message"), it) } }
            row { InfoRow(L("chat.details.messages"), (conversation.messageCount ?: state.messages.size).toString()) }
        }

        // Filing: only alone with Maurice, and only among the member's own domains — one row, its choices in a menu.
        if (!room && ownDomains.isNotEmpty()) {
            val bound = ownDomains.firstOrNull { it.id == conversation.mauriceId }
            FormSection(null, footer = if (conversation.mauriceBoundBy == "auto") L("chat.details.domain.auto") else null) {
                row {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        Row(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(L("chat.details.domain"), fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
                            Text(bound?.name ?: L("chat.details.domain.none"), fontSize = 15.sp, color = theme.inkSoft)
                            Icon(eu.chezmaurice.ui.DomainGlyphs.of("chevron.right"), null, tint = theme.inkMute, modifier = Modifier.padding(start = 6.dp).size(12.dp).graphicsLayer { rotationZ = 90f })
                        }
                        DropdownMenu(open, { open = false }, containerColor = theme.surface) {
                            @Composable fun item(name: String, id: String?) = DropdownMenuItem(
                                text = { Text(name, color = theme.ink) },
                                leadingIcon = { if (bound?.id == id) Icon(eu.chezmaurice.ui.DomainGlyphs.of("checkmark"), null, tint = theme.ink, modifier = Modifier.size(16.dp)) },
                                onClick = { open = false; scope.launch { controller.setDomain(id) } },
                            )
                            item(L("chat.details.domain.none"), null)
                            for (d in ownDomains) item(d.name, d.id)
                        }
                    }
                }
            }
        }

        // The same switch as the coin under each reply: the whole conversation's meter.
        val showCost = LocalTurnCost.current?.on?.collectAsState()?.value == true
        if (showCost) UsageSection(ConversationUsage.of(state.messages.filter { it.isAssistant }.map { it.usage }))

        if (room) {
            FormSection(L("chat.details.people")) {
                for (p in state.participants) row {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(p.displayName, p.avatarColor, absoluteUrl(serverUrl, p.avatarUrl), size = 28.dp)
                        Text(p.displayName, fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
                        // Anyone but you may be taken out (added by mistake, say) — by whoever
                        // opened the room, or the household's admin: the server refuses
                        // anyone else (403 not_owner, 26 November 2026).
                        if (p.memberId != me.id && canRemoveOthers(state.participants, me.id, me.role == eu.chezmaurice.core.model.Role.Admin)) {
                            val label = L("chat.remove_participant")
                            IconButton(onClick = { controller.removeParticipant(p.memberId) }, modifier = Modifier.size(30.dp).semantics { contentDescription = label }) {
                                // minus.circle.fill
                                Box(Modifier.size(20.dp).clip(CircleShape).background(Color.Red.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(width = 10.dp, height = 2.dp).background(Color.White))
                                }
                            }
                        }
                    }
                }
            }
            FormSection(null) {
                row {
                    val red = Color(0xFFC0392B)
                    Row(Modifier.fillMaxWidth().clickable { controller.leave(); onDismiss() }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(eu.chezmaurice.ui.DomainGlyphs.of("rectangle.portrait.and.arrow.right"), null, tint = red, modifier = Modifier.size(18.dp))
                        Text(L("chat.leave_room"), fontSize = 15.sp, color = red)
                    }
                }
            }
        }
    }
}

/**
 * A sheet laid out as an iOS form: its head — [dismiss] on the left, the
 * title, the one [action] on the right — then grouped rows on the page's colour.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FormSheet(
    title: String, onDismiss: () -> Unit, dismiss: String = L("common.done"), action: String? = null, actionEnabled: Boolean = true,
    /** The action under way: a spinner in its place. */
    busy: Boolean = false,
    onAction: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LocalMauriceTheme.current
    // Fully open from the start: a half-open sheet stays under the keyboard.
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = theme.bg, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetHeader(title, onDone = onDismiss, doneLabel = dismiss) {
            if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 14.dp).size(18.dp), color = theme.inkMute, strokeWidth = 2.dp)
            else if (action != null) Text(
                action, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (actionEnabled) theme.ink else theme.inkMute,
                modifier = Modifier.clip(CircleShape).clickable(enabled = actionEnabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp), content = content,
        )
    }
}

/** Counts the rows of a [FormSection], for the hairline between two of them. */
internal class FormRows { var count = 0 }

@Composable
internal inline fun FormRows.row(content: @Composable () -> Unit) {
    if (count++ > 0) eu.chezmaurice.maurice.settings.SetDivider()
    content()
}

/** A group of rows on one card, under its eyebrow and over its footnote. */
@Composable
internal fun FormSection(title: String?, footer: String? = null, content: @Composable FormRows.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) eu.chezmaurice.maurice.settings.SetKicker(title)
        eu.chezmaurice.maurice.settings.SetCard { FormRows().content() }
        if (footer != null) eu.chezmaurice.maurice.settings.SetCaption(footer)
    }
}

/** A row's text field: no box of its own, the card is its ground. */
@Composable
internal fun FormField(
    value: String, placeholder: String, singleLine: Boolean = false, onDone: (() -> Unit)? = null,
    /** The keyboard, when it is not a sentence's (an address, a code). */
    keyboard: KeyboardOptions? = null,
    onChange: (String) -> Unit,
) {
    val theme = LocalMauriceTheme.current
    androidx.compose.foundation.text.BasicTextField(
        value, onChange, singleLine = singleLine, maxLines = if (singleLine) 1 else 5,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = theme.ink),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(theme.ink),
        keyboardOptions = keyboard ?: KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }, onGo = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        decorationBox = { inner -> Box { if (value.isEmpty()) Text(placeholder, fontSize = 16.sp, color = theme.inkMute); inner() } },
    )
}

/**
 * *Cost and tokens* (`usageSection`): total cost first, then what the cache
 * did for it, the token split, and which models did the work. Unpriced turns
 * fall back to token volume rather than a false "0 €".
 */
@Composable
private fun UsageSection(u: ConversationUsage) {
    val theme = LocalMauriceTheme.current
    val language = LocalAppLanguage.current
    fun money(v: Double) = UsageFormat.money(v, language)
    FormSection(L("chat.details.usage")) {
    @Composable fun InfoRow(label: String, value: String) = row { eu.chezmaurice.maurice.chat.InfoRow(label, value) }
    if (u.turns == 0) {
        Text(L("chat.details.usage.empty"), fontSize = 13.sp, color = theme.inkMute, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
        return@FormSection
    }
    val cost = u.cost
    if (cost != null) {
        InfoRow(L("chat.details.usage.total"), money(cost))
        if (u.pricedTurns < u.turns) InfoRow(L("chat.details.usage.priced_turns"), "${u.pricedTurns} / ${u.turns}")
        u.averageCost?.let { InfoRow(L("chat.details.usage.average"), money(it)) }
        u.costliestTurn?.takeIf { u.pricedTurns > 1 }?.let { InfoRow(L("chat.details.usage.costliest"), money(it)) }
        u.costUncached?.let { uncached ->
            InfoRow(L("chat.details.usage.without_cache"), money(uncached))
            u.saved?.takeIf { it > 0 }?.let { InfoRow(L("chat.details.usage.saved"), money(it)) }
        }
    } else {
        InfoRow(L("chat.details.usage.total"), L("chat.details.usage.unpriced"))
    }
    InfoRow(L("chat.details.usage.turns"), if (u.unmetered > 0) L("chat.details.usage.turns_unmetered", u.turns, u.unmetered) else "${u.turns}")
    InfoRow(L("chat.details.usage.rounds"), "${u.rounds}")
    u.cacheHitRate?.let { InfoRow(L("chat.details.usage.cache"), UsageFormat.percent(it)) }
    InfoRow(L("chat.details.usage.prompt"), L("chat.details.usage.prompt_split", UsageFormat.tokens(u.input), UsageFormat.tokens(u.cacheRead), UsageFormat.tokens(u.cacheWrite)))
    InfoRow(L("chat.details.usage.reply"), UsageFormat.tokens(u.output))
    InfoRow(L("chat.details.usage.tokens"), UsageFormat.tokens(u.totalTokens))
    for (share in u.models) {
        InfoRow(share.model, L("chat.details.usage.model_share", share.turns, share.cost?.let(::money) ?: L("chat.details.usage.unpriced")))
    }
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    val theme = LocalMauriceTheme.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
        Text(value, fontSize = 15.sp, color = theme.inkSoft, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, onSelect: () -> Unit) {
    val theme = LocalMauriceTheme.current
    // An inline picker's row: the one chosen carries the tick.
    Row(Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.RadioButton, onClick = onSelect).semantics { this.selected = selected }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
        if (selected) Icon(eu.chezmaurice.ui.DomainGlyphs.of("checkmark"), null, tint = theme.ink, modifier = Modifier.size(16.dp))
    }
}

private val REASONS = listOf("spam", "harassment_or_bullying", "sexual_content", "child_safety", "other")

/** Why a reply of Maurice's is reported (`AIReplyReason`). */
private val AI_REASONS = listOf("harmful_or_misleading", "sexual_content", "harassment_or_bullying", "child_safety", "other")

/** The publisher, for what is about the app itself (`SafetyLinks.publisherContact`). */
private const val PUBLISHER_CONTACT = "safety@chezmaurice.eu"

/** A small flag, as SF Symbols' "flag": report this reply. */
val FlagIcon: androidx.compose.ui.graphics.vector.ImageVector by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("flag", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M5,3 L6.6,3 L6.6,21 L5,21 Z M7.4,4 C10,2.6 12,5.6 15,4.6 C16.6,4.1 18,3.6 19,3.4 L19,13 C18,13.2 16.6,13.7 15,14.2 C12,15.2 10,12.2 7.4,13.6 Z"
            ).toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
        )
    }.build()
}

/**
 * Report a reply of Maurice's, in any conversation, private ones included
 * (`ReportSheet`, `ai_reply`): what is shared and with whom is said before
 * sending — the reply and the question before it go to the household's admin
 * — and the publisher's address after. Child safety also points to the authorities.
 */
@Composable
fun AiReplyReportDialog(messageId: String, controller: ChatController, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf(AI_REASONS.first()) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    FormSheet(
        L("report.ai.title"), onDismiss, dismiss = if (sent) L("report.ai.done") else L("report.ai.cancel"),
        action = if (sent) null else L("report.ai.send"), actionEnabled = !sending,
        onAction = {
            sending = true
            scope.launch {
                sent = controller.report("ai_reply", messageId, reason, note.ifEmpty { null })
                sending = false
            }
        },
    ) {
        if (sent) {
            FormSection(null) {
                row { Text(L("report.ai.sent"), fontSize = 15.sp, color = theme.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                row { SelectionContainer { Text(L("report.ai.publisher", PUBLISHER_CONTACT), fontSize = 12.5.sp, color = theme.inkSoft, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) } }
            }
            if (reason == "child_safety") FormSection(L("report.ai.authority.header")) {
                row { Text(L("report.ai.authority"), fontSize = 15.sp, color = theme.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                row { LinkRow("NCMEC CyberTipline (US)") { uri.openUri("https://report.cybertip.org") } }
                row { LinkRow("Child Focus (BE)") { uri.openUri("https://www.stopchildporno.be") } }
            }
        } else {
            FormSection(null) { row { Text(L("report.ai.disclosure"), fontSize = 14.sp, color = theme.inkSoft, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) } }
            FormSection(L("report.ai.reason")) { for (r in AI_REASONS) row { Choice(L("report.ai.reason.$r"), reason == r) { reason = r } } }
            FormSection(L("report.ai.note")) { row { FormField(note, L("report.ai.note.placeholder")) { note = it } } }
        }
    }
}

@Composable
private fun LinkRow(label: String, onClick: () -> Unit) =
    Text(label, fontSize = 15.sp, color = LocalMauriceTheme.current.ink, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp))

/**
 * Report a message of a shared room to the server's operator — `ReportSheet`.
 * A child-safety report also points to the authorities, who can act where
 * the operator can't.
 */
@Composable
fun ReportDialog(messageId: String, controller: ChatController, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf(REASONS.first()) }
    var note by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    FormSheet(
        L("report.title"), onDismiss, dismiss = if (sent) L("common.done") else L("common.cancel"),
        action = if (sent) null else L("report.submit"), actionEnabled = !sending,
        onAction = {
            sending = true
            scope.launch {
                val ok = controller.report("message", messageId, reason, note.ifEmpty { null })
                sending = false
                if (ok) { if (reason == "child_safety") sent = true else onDismiss() }
            }
        },
    ) {
        if (sent) {
            FormSection(null) { row { Text(L("report.sent"), fontSize = 15.sp, color = theme.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) } }
            if (reason == "child_safety") FormSection(L("report.authority_title"), footer = L("report.authority_elsewhere")) {
                row { Text(L("report.authority_body"), fontSize = 15.sp, color = theme.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) }
                row { LinkRow(L("report.authority_ncmec")) { uri.openUri("https://report.cybertip.org/") } }
            }
        } else {
            FormSection(L("report.reason")) { for (r in REASONS) row { Choice(L("report.reason.$r"), reason == r) { reason = r } } }
            FormSection(L("report.note")) { row { FormField(note, L("report.note_placeholder")) { note = it } } }
        }
    }
}

/**
 * Who is in the conversation, and whom to add — iOS `AddParticipantSheet`,
 * behind the header's person-and-plus. Adding someone turns a conversation
 * into a room.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddParticipantSheet(state: ChatState, me: Member, serverUrl: String, controller: ChatController, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    var addable by remember { mutableStateOf<List<Member>?>(null) }
    LaunchedEffect(state.activeId) { addable = controller.addable() }
    val others = state.participants.filter { it.memberId != me.id }
    val mayRemove = canRemoveOthers(state.participants, me.id, me.role == eu.chezmaurice.core.model.Role.Admin)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = theme.surface, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetHeader(L("chat.participants_title"), onDone = onDismiss)
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Who is here: anyone added by mistake can be taken out.
            if (others.isNotEmpty()) {
                eu.chezmaurice.maurice.settings.SetKicker(L("chat.in_this_room"))
                for (p in others) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(p.displayName, p.avatarColor, absoluteUrl(serverUrl, p.avatarUrl), size = 28.dp)
                        Text(p.displayName, fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
                        if (mayRemove) {
                            val label = L("chat.remove_participant")
                            IconButton(onClick = { controller.removeParticipant(p.memberId) }, modifier = Modifier.size(30.dp).semantics { contentDescription = label }) {
                                Box(Modifier.size(20.dp).clip(CircleShape).background(Color.Red.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                                    Box(Modifier.size(width = 10.dp, height = 2.dp).background(Color.White))
                                }
                            }
                        }
                    }
                }
            }
            eu.chezmaurice.maurice.settings.SetKicker(L("chat.add_to_room"))
            val people = addable
            if (people != null && people.isEmpty()) Text(L("chat.everyone_here"), fontSize = 14.sp, color = theme.inkMute)
            for (m in people.orEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { controller.addParticipant(m.id); onDismiss() }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Avatar(m.displayName, m.avatarColor, absoluteUrl(serverUrl, m.avatarUrl), size = 28.dp)
                    Text(m.displayName, fontSize = 15.sp, color = theme.ink, modifier = Modifier.weight(1f))
                    Text("+", fontSize = 18.sp, color = theme.inkMute)
                }
            }
        }
    }
}
