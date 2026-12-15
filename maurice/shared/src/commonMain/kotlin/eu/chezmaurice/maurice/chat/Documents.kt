package eu.chezmaurice.maurice.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.chat.DocumentNotice
import eu.chezmaurice.core.chat.DocumentSession
import eu.chezmaurice.core.chat.DocumentsApi
import eu.chezmaurice.core.model.ConversationDocument
import eu.chezmaurice.core.model.DocumentCard
import eu.chezmaurice.core.model.DocumentRefusal
import eu.chezmaurice.core.model.DocumentVersion
import eu.chezmaurice.core.model.DocumentVersionText
import eu.chezmaurice.core.model.documentFileName
import eu.chezmaurice.maurice.platform.rememberFileSaver
import eu.chezmaurice.maurice.settings.SetButton
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement

// ── A conversation's documents ───────────────────────────────────
//
// A document is a text that Maurice writes and revises beside the thread,
// turn by turn, for everyone in the conversation (server:
// services/conversationDocuments.ts). Here, as in iOS's `DocumentViews.swift`:
// the button that opens it, the card a reply leaves when Maurice wrote in it,
// and the panel itself — read, changed by hand (one person at a time), its
// past states, a file of it, a copy in one's notes.

/** What the thread knows of the conversation's documents, for its cards and its lines. */
class ThreadDocuments(
    /** The conversation's documents; null when the household says nothing of them. */
    val known: List<ConversationDocument>?,
    val open: (String) -> Unit,
) {
    /** Taken away since: what points to it stays, and opens nothing. */
    fun gone(id: String): Boolean = known != null && known.none { it.id == id }
    fun has(id: String): Boolean = known?.any { it.id == id } == true
}

val LocalThreadDocuments = compositionLocalOf<ThreadDocuments?> { null }

/** From this width the document stands beside the thread; under it, over the thread. */
internal val DOCUMENT_BESIDE = 680.dp

// MARK: The button among the conversation's controls

/**
 * Shown once the conversation has a document (`DocumentsButton`). One
 * document opens at a tap, and closes at the next; several are offered in a
 * menu.
 */
@Composable
internal fun DocumentsButton(documents: List<ConversationDocument>, shownId: String?, onShow: (String?) -> Unit) {
    if (documents.isEmpty()) return
    val theme = LocalMauriceTheme.current
    var menu by remember { mutableStateOf(false) }
    Box(
        Modifier.size(CONTROL).clickable(role = Role.Button) {
            val only = documents.singleOrNull()
            if (only != null) onShow(if (shownId == only.id) null else only.id) else menu = true
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(DomainGlyphs.of("doc.text"), L("document.open_help"), tint = if (shownId != null) theme.ink else theme.inkSoft, modifier = Modifier.size(20.dp))
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = theme.surface) {
            for (d in documents) DropdownMenuItem(
                text = { Text(d.title.ifEmpty { L("document.untitled") }, color = theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                onClick = { menu = false; onShow(d.id) },
            )
        }
    }
}

// MARK: The card under a reply

/**
 * What a reply leaves when Maurice wrote in a document (`DocumentCard`): its
 * title, what he did, and a way to it.
 */
@Composable
internal fun DocumentCardView(data: JsonElement) {
    val card = DocumentCard.of(data) ?: return
    val theme = LocalMauriceTheme.current
    val documents = LocalThreadDocuments.current
    val gone = documents?.gone(card.id) == true
    val what = when (card.action) {
        "created" -> L("document.card.created")
        "rewritten" -> L("document.card.rewritten")
        else -> L("document.card.edited")
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(theme.surface).border(0.5.dp, theme.rule, shape)
            .clickable(enabled = !gone && documents != null, role = Role.Button) { documents?.open(card.id) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp, 44.dp).clip(RoundedCornerShape(6.dp)).background(theme.surfaceAlt), contentAlignment = Alignment.Center) {
            Icon(DomainGlyphs.of("doc.text"), null, tint = theme.inkSoft, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(card.title.ifEmpty { L("document.untitled") }, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (gone) L("document.card.gone") else "$what · " + L("document.version", card.version), fontSize = 12.sp, color = theme.inkMute)
        }
        if (!gone) Icon(DomainGlyphs.of("chevron.right"), null, tint = theme.inkMute, modifier = Modifier.size(16.dp))
    }
}

// MARK: The panel

/**
 * The panel of the document open beside the thread, and what the member is
 * typing in it. Kept above the panel, so that it survives the panel moving
 * from beside the thread to over it when the window narrows.
 */
class DocumentPanelState(val session: DocumentSession) {
    var draftTitle by mutableStateOf("")
    var draft by mutableStateOf(TextFieldValue(""))

    /** Before a message goes to Maurice: what is being typed here is saved first (`DocumentSession.saveBeforeAsking`). */
    suspend fun saveBeforeAsking(): Boolean = session.saveBeforeAsking(draftTitle, draft.text)
}

/** "Version 4 · Maurice, for Anna" / "Version 5 · Anna". */
internal fun documentByline(d: ConversationDocument, words: (String, Array<Any?>) -> String): String {
    val v = words("document.version", arrayOf(d.version))
    val who = d.updatedBy?.displayName.orEmpty()
    if (d.byMaurice) return if (who.isEmpty()) "$v · Maurice" else "$v · " + words("document.by_maurice_for", arrayOf(who))
    return if (who.isEmpty()) v else "$v · $who"
}

/** The server's refusals, and what was done, in the member's words (`DocumentPanel.words(for:)`). */
internal fun documentNoticeText(notice: DocumentNotice, words: (String, Array<Any?>) -> String): String = when (notice) {
    is DocumentNotice.Kept -> words("document.kept", arrayOf(notice.title))
    DocumentNotice.KeepFailed -> words("document.keep_failed", emptyArray())
    DocumentNotice.HoldLost -> words("document.refused.hold_lost", emptyArray())
    is DocumentNotice.Refused -> when (val why = notice.why) {
        is DocumentRefusal.BeingEdited -> words("document.refused.being_edited", emptyArray())
        is DocumentRefusal.Stale -> words("document.refused.stale", emptyArray())
        is DocumentRefusal.AiConsent -> words("document.refused.ai_consent", emptyArray())
        DocumentRefusal.Forbidden -> words("document.refused.forbidden", emptyArray())
        DocumentRefusal.ReadOnly -> words("document.refused.read_only", emptyArray())
        DocumentRefusal.TooLong -> words("document.refused.too_long", emptyArray())
        DocumentRefusal.Gone -> words("document.card.gone", emptyArray())
        DocumentRefusal.TooMany -> "too_many"
        is DocumentRefusal.Other -> why.message
    }
}

/**
 * The document beside the thread (`DocumentPanel`): a column on a wide
 * window, over the thread on a phone. It follows the conversation's list —
 * when Maurice or someone else changes the document, the text is read again,
 * unless this member is in the middle of changing it by hand.
 */
@Composable
internal fun DocumentPanel(
    panel: DocumentPanelState,
    /** What the conversation's list says of it now (its version, who holds it); null when it is not in it. */
    listed: ConversationDocument?,
    /** The conversation's list is known, so a document that is not in it is gone. */
    listKnown: Boolean,
    memberId: String,
    /** This member opened the conversation: they may take any of its documents away. */
    openedConversation: Boolean,
    /** Nothing is written in this conversation (received from another household). */
    readOnly: Boolean,
    serverUrl: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val session = panel.session
    val view by session.view.collectAsState()
    val scope = rememberCoroutineScope()
    val doc = view.document
    val gone = view.gone || (listKnown && listed == null)
    val holder = listed?.heldByOther(memberId)
    var menu by remember { mutableStateOf(false) }
    var showVersions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(session) { if (session.view.value.let { it.document == null && !it.gone && it.loadError == null }) session.load() }
    // Maurice wrote in it, or someone saved: read it again.
    LaunchedEffect(session, listed?.version) { session.follow(listed) }

    // A file of it, where the member says (Android: the system's "save to"; desktop: a save dialog).
    val savers = DocumentsApi.EXPORT_TYPES.mapValues { (format, mime) ->
        rememberFileSaver(mime) { target -> if (target != null) scope.launch { session.export(format) { target.write(it) } } }
    }

    Column(modifier.background(theme.bg)) {
        // The title, and what can be done with the document.
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (view.editing) {
                BasicTextField(
                    panel.draftTitle, { panel.draftTitle = it }, singleLine = true, enabled = !view.saving && !gone,
                    textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.ink),
                    cursorBrush = SolidColor(theme.ink), modifier = Modifier.weight(1f),
                    decorationBox = { field ->
                        Box { if (panel.draftTitle.isEmpty()) Text(L("document.title_field"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.inkMute); field() }
                    },
                )
                SetButton(L("common.cancel"), small = true, enabled = !view.saving) { scope.launch { session.cancelEditing() } }
                SetButton(L("common.save"), small = true, prominent = true, busy = view.saving, enabled = !gone && panel.draftTitle.isNotBlank()) {
                    scope.launch { session.save(panel.draftTitle, panel.draft.text) }
                }
            } else {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        // One that is gone before it was read has no title to show: "Document".
                        (doc?.title ?: listed?.title)?.takeIf { it.isNotEmpty() } ?: L(if (gone && doc == null) "document.open_help" else "document.untitled"),
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (doc != null && !gone) Text(documentByline(doc) { key, args -> strings(key, *args) }, fontSize = 11.5.sp, color = theme.inkMute, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (view.busy) CircularProgressIndicator(Modifier.size(16.dp), color = theme.inkMute, strokeWidth = 2.dp)
                if (!gone) Box(
                    Modifier.size(36.dp).clip(CircleShape).alpha(if (doc == null) 0.4f else 1f).clickable(enabled = doc != null, role = Role.Button) { menu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(DomainGlyphs.of("ellipsis"), L("chat.details"), tint = theme.inkSoft, modifier = Modifier.size(20.dp))
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = theme.surface) {
                        @Composable fun item(label: String, symbol: String, enabled: Boolean = true, tint: Color = theme.ink, action: () -> Unit) = DropdownMenuItem(
                            text = { Text(label, color = if (enabled) tint else theme.inkMute.copy(alpha = 0.6f)) }, enabled = enabled,
                            leadingIcon = { Icon(DomainGlyphs.of(symbol), null, Modifier.size(18.dp), tint = if (enabled) tint else theme.inkMute.copy(alpha = 0.6f)) },
                            onClick = { menu = false; action() },
                        )
                        if (!readOnly) item(L("document.edit"), "pencil", enabled = holder == null) {
                            scope.launch {
                                if (session.startEditing()) session.view.value.document?.let {
                                    panel.draftTitle = it.title
                                    panel.draft = TextFieldValue(it.content.orEmpty())
                                }
                            }
                        }
                        item(L("document.versions"), "clock.arrow.circlepath") { showVersions = true }
                        HorizontalDivider(color = theme.rule)
                        item(L("document.export.word"), "doc.richtext") { savers["docx"]?.invoke(documentFileName(doc?.title.orEmpty(), "docx")) }
                        item(L("document.export.pdf"), "doc") { savers["pdf"]?.invoke(documentFileName(doc?.title.orEmpty(), "pdf")) }
                        item(L("document.export.markdown"), "doc.text") { savers["md"]?.invoke(documentFileName(doc?.title.orEmpty(), "md")) }
                        HorizontalDivider(color = theme.rule)
                        item(L("document.keep"), "square.and.arrow.down") { scope.launch { session.keep() } }
                        // Whoever made it takes it away; so does whoever opened the conversation.
                        if (!readOnly && (doc?.createdBy?.id == memberId || openedConversation)) {
                            HorizontalDivider(color = theme.rule)
                            item(L("document.delete"), "trash", tint = Color(0xFFC0392B)) { confirmDelete = true }
                        }
                    }
                }
                Box(Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(DomainGlyphs.of("xmark"), L("common.close"), tint = theme.inkSoft, modifier = Modifier.size(16.dp))
                }
            }
        }
        HorizontalDivider(color = theme.rule)
        if (gone && view.editing) Banner(L("document.card.gone"), Icons.Outlined.Info)
        else if (holder != null && !view.editing && !gone) Banner(L("document.being_edited", holder.displayName), DomainGlyphs.of("pencil"))
        view.notice?.let { Banner(documentNoticeText(it) { key, args -> strings(key, *args) }, Icons.Outlined.Info) }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                // What was typed stays in sight, to be copied, even when the document is gone.
                view.editing -> BasicTextField(
                    panel.draft, { panel.draft = it }, enabled = !view.saving, readOnly = gone,
                    textStyle = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontFamily = FontFamily.Monospace, color = theme.ink),
                    cursorBrush = SolidColor(theme.ink),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
                )
                // Taken away — by someone here, or before the card that led to it was tapped.
                gone -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(DomainGlyphs.of("doc.text"), null, tint = theme.inkMute, modifier = Modifier.size(28.dp))
                    Text(L("document.card.gone"), fontSize = 14.sp, color = theme.inkMute, textAlign = TextAlign.Center)
                }
                doc != null -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    SelectionContainer {
                        ReplyText(doc.content.orEmpty(), serverUrl, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp))
                    }
                }
                view.loadError != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(view.loadError.orEmpty(), fontSize = 13.sp, color = theme.inkMute, textAlign = TextAlign.Center)
                    SetButton(L("document.retry"), small = true) { scope.launch { session.load() } }
                }
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = theme.inkMute, strokeWidth = 2.dp)
            }
        }
    }

    if (showVersions && doc != null) DocumentVersionsSheet(session, doc, canRestore = !readOnly && holder == null, serverUrl) { showVersions = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(L("document.delete.confirm"), fontSize = 17.sp) },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; scope.launch { if (session.delete()) onClose() } }) { Text(L("document.delete"), color = Color(0xFFC0392B)) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(L("common.cancel")) } },
        containerColor = theme.surface,
    )
}

@Composable
private fun Banner(text: String, symbol: ImageVector) {
    val theme = LocalMauriceTheme.current
    Row(Modifier.fillMaxWidth().background(theme.surfaceAlt).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(symbol, null, tint = theme.inkSoft, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.5.sp, color = theme.inkSoft)
    }
}

// MARK: Past states

/** "Maurice, for Anna · 2026-12-15 10:02" — who wrote a past state, and when. */
internal fun documentVersionAuthor(v: DocumentVersion, words: (String, Array<Any?>) -> String): String {
    val who = v.author?.displayName.orEmpty()
    val day = v.createdAt.take(16).replace("T", " ")
    val by = if (v.via == "maurice") (if (who.isEmpty()) "Maurice" else words("document.by_maurice_for", arrayOf(who))) else who
    return if (by.isEmpty()) day else "$by · $day"
}

/**
 * The document's earlier states, newest first (`DocumentVersionsSheet`): who
 * wrote each, and a way back to it. Going back makes a new version; nothing
 * is lost.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentVersionsSheet(session: DocumentSession, document: ConversationDocument, canRestore: Boolean, serverUrl: String, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf<List<DocumentVersion>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<DocumentVersionText?>(null) }
    LaunchedEffect(session) { versions = session.versions(); failed = versions == null }
    // What the server refuses is said in the panel, under the sheet: the sheet leaves, so that it is read.

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = theme.bg) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            SheetHeader(
                title = shown?.let { L("document.version", it.version) } ?: L("document.versions"),
                onDone = onDismiss, onBack = shown?.let { { shown = null } }, doneLabel = L("common.close"),
            ) {
                val open = shown
                if (open != null && open.version != document.version && canRestore) Text(
                    L("document.versions.restore"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.ink,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) {
                        scope.launch { session.restore(open.version); onDismiss() }
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            val open = shown
            val list = versions
            when {
                open != null -> Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    SelectionContainer { ReplyText(open.content, serverUrl, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(20.dp)) }
                }
                list != null -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                    for (v in list) {
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                scope.launch { session.version(v.version).let { if (it != null) shown = it else onDismiss() } }
                            }.padding(horizontal = 20.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(L("document.version", v.version), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = theme.ink)
                                Text(documentVersionAuthor(v) { key, args -> strings(key, *args) }, fontSize = 12.sp, color = theme.inkMute)
                            }
                            if (v.version == document.version) Text(L("document.versions.current"), fontSize = 11.5.sp, color = theme.inkMute)
                        }
                        HorizontalDivider(color = theme.rule, modifier = Modifier.padding(start = 20.dp))
                    }
                }
                failed -> LaunchedEffect(Unit) { onDismiss() }
                else -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = theme.inkMute, strokeWidth = 2.dp)
                }
            }
        }
    }
}
