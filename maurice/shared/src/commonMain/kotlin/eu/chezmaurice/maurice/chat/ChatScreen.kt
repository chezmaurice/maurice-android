package eu.chezmaurice.maurice.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.combinedClickable
import eu.chezmaurice.core.model.LinkCard
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import eu.chezmaurice.core.model.before
import eu.chezmaurice.core.model.RoomLine
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.DisposableEffect
import eu.chezmaurice.core.dictation.Recording
import eu.chezmaurice.maurice.platform.Recorder
import eu.chezmaurice.maurice.platform.rememberMicPermission
import eu.chezmaurice.maurice.platform.rememberRecorder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.text.font.FontWeight
import eu.chezmaurice.core.model.Participant
import eu.chezmaurice.core.model.ConversationEntry
import eu.chezmaurice.ui.hexColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.ContentScale
import eu.chezmaurice.core.media.PhotoSize
import eu.chezmaurice.maurice.platform.normalizeToJpeg
import eu.chezmaurice.maurice.platform.rememberPhotoPicker
import eu.chezmaurice.maurice.platform.rememberCamera
import eu.chezmaurice.maurice.platform.rememberFilePicker
import eu.chezmaurice.maurice.platform.rememberImageClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import eu.chezmaurice.ui.MauriceIcons
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import eu.chezmaurice.maurice.platform.plainTextClip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.navigationBarsPadding
import eu.chezmaurice.maurice.consent.AiDeclinedBanner
import eu.chezmaurice.maurice.consent.LocalAiConsent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.chat.ChatController
import eu.chezmaurice.core.chat.ChatState
import eu.chezmaurice.core.chat.Streaming
import eu.chezmaurice.core.chat.Piece
import eu.chezmaurice.core.chat.Snippet
import eu.chezmaurice.core.chat.ToolStep
import eu.chezmaurice.core.chat.answerCards
import eu.chezmaurice.core.chat.tidyPartialMarkdown
import eu.chezmaurice.core.chat.withoutReviewFooter
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import eu.chezmaurice.core.model.Household
import eu.chezmaurice.core.model.Member
import eu.chezmaurice.core.model.Message
import eu.chezmaurice.ui.BoaterHat
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import eu.chezmaurice.maurice.domains.DomainGreeting
import eu.chezmaurice.maurice.domains.DomainPastilles
import eu.chezmaurice.maurice.domains.LocalDomains
import eu.chezmaurice.maurice.domains.ModelPill
import eu.chezmaurice.maurice.domains.pastilles
import androidx.compose.material.icons.filled.Add
import eu.chezmaurice.maurice.composer.AddContextSheet
import eu.chezmaurice.maurice.composer.ContextTray
import eu.chezmaurice.maurice.composer.ConversationToolsSheet
import eu.chezmaurice.maurice.composer.LocalComposer
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.Avatar
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle

/**
 * A conversation, and the document open beside it when one is
 * (`ChatView`'s inspector): a column of its own where the window is wide
 * enough, over the thread on a phone.
 */
@Composable
fun ChatScreen(
    state: ChatState,
    household: Household,
    member: Member,
    controller: ChatController,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** On a phone, where the list of conversations is a drawer: opens it. */
    onMenu: (() -> Unit)? = null,
) {
    val theme = LocalMauriceTheme.current
    val shownId = state.shownDocumentId
    // The open document's session, and what is being typed in it: above the
    // panel, which moves when the window crosses the width of two columns.
    val panel = remember(controller, state.activeId, shownId) { shownId?.let(controller::documentSession)?.let(::DocumentPanelState) }
    DisposableEffect(panel) { onDispose { panel?.session?.close() } }
    val close = { controller.showDocument(null) }
    val beforeAsking: (suspend () -> Boolean)? = if (panel != null) ({ panel.saveBeforeAsking() }) else null
    val document: @Composable (Modifier) -> Unit = { m ->
        if (panel != null) DocumentPanel(
            panel,
            listed = state.documents?.firstOrNull { it.id == shownId },
            listKnown = state.documents != null,
            memberId = member.id,
            openedConversation = state.active?.userId == member.id || state.participants.any { it.memberId == member.id && it.role == "owner" },
            readOnly = state.activeReceivedFrom != null,
            serverUrl = household.serverUrl,
            onClose = close,
            modifier = m,
        )
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(theme.bg)) {
        val beside = maxWidth >= DOCUMENT_BESIDE
        val besideWidth = (maxWidth / 2).coerceIn(340.dp, 480.dp)
        Row(Modifier.fillMaxSize()) {
            ConversationPane(
                state, household, member, controller, onBack, Modifier.weight(1f).fillMaxHeight(), onMenu,
                beforeAsking = beforeAsking,
            )
            if (panel != null && beside) {
                androidx.compose.material3.VerticalDivider(color = theme.rule)
                document(Modifier.width(besideWidth).fillMaxHeight().statusBarsPadding().imePadding().navigationBarsPadding())
            }
        }
        if (panel != null && !beside) {
            BackHandlerCompat(close)
            // Over the thread, which hears nothing of what is tapped here.
            document(Modifier.fillMaxSize().pointerInput(Unit) {}.background(theme.bg).statusBarsPadding().imePadding().navigationBarsPadding())
        }
    }
}

/** The conversation itself: its controls, its thread, its composer. */
@Composable
private fun ConversationPane(
    state: ChatState,
    household: Household,
    member: Member,
    controller: ChatController,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onMenu: (() -> Unit)? = null,
    /**
     * Called before a message goes to Maurice, when a document is open: what
     * the member is typing in it is saved first. False: it could not be, and
     * the message stays in the composer.
     */
    beforeAsking: (suspend () -> Boolean)? = null,
) {
    val theme = LocalMauriceTheme.current
    // Changes twice a turn; the text itself is read only by the reply row.
    val hasLive by controller.hasLive.collectAsState()
    var showDetails by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    // Tapping a line about the room's table asks for the tray, which lives below the thread.
    var trayOpenRequest by remember(state.activeId) { mutableStateOf(0) }
    var showSuggestions by remember { mutableStateOf(false) }
    // The message being reported, when the report dialog is open.
    var reporting by remember { mutableStateOf<String?>(null) }
    var reportingReply by remember { mutableStateOf<String?>(null) }
    val blockScope = rememberCoroutineScope()

    // Where the thread scrolls (ThreadScroll): a question sent goes to the
    // top and the reply writes itself under it. Kept across the list's
    // mounts: a first question is armed before the thread exists.
    val density = LocalDensity.current
    val scroll = remember(density) {
        with(density) { ThreadScroll(air = PIN_AIR.toPx(), bottomPadding = THREAD_PADDING.toPx()) }
    }
    // Opening or switching a conversation: to its end, following. The
    // conversation a first question has just created keeps it pinned.
    val shownConversation = remember { arrayOf(state.activeId) }
    LaunchedEffect(state.activeId) {
        val from = shownConversation[0]
        if (from != state.activeId) {
            scroll.opened(state.activeId, created = from == null && state.messages.isNotEmpty())
            shownConversation[0] = state.activeId
        }
    }

    Column(modifier.background(theme.bg).statusBarsPadding().imePadding()) {
        // No bar: round controls set on the page (iOS ConversationHeaderView, EmptyConversationHeader).
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).height(CONTROL), verticalAlignment = Alignment.CenterVertically) {
            when {
                // On a phone the list is a drawer: the page not begun shows the way to it, a conversation the way back.
                onMenu != null && state.active == null -> RoundControl(Icons.Default.Menu, L("chat.back_to_conversations"), onClick = onMenu)
                onMenu != null -> RoundControl(eu.chezmaurice.ui.DomainGlyphs.of("chevron.left"), L("chat.back_to_conversations"), onClick = onMenu)
                onBack != null -> RoundControl(eu.chezmaurice.ui.DomainGlyphs.of("chevron.left"), L("chat.back_to_conversations"), onClick = onBack)
            }
            // The member's domains this conversation has to do with.
            val domainStore = LocalDomains.current
            val marks: @Composable () -> Unit = {
                if (domainStore != null) {
                    val domains by domainStore.state.collectAsState()
                    val blocks = state.messages.flatMap { it.data.orEmpty() }
                    val list = remember(domains.rows, state.active?.mauriceId, state.active?.mauriceBoundBy, blocks) {
                        pastilles(domains.rows, member.id, state.active?.mauriceId, state.active?.mauriceBoundBy == "auto", blocks)
                    }
                    DomainPastilles(list, controller, canBind = state.activeId != null && state.participants.size <= 1, size = 30.dp)
                }
            }
            if (onMenu != null) {
                // The title is behind ⋯, with what else the conversation says of itself.
                Spacer(Modifier.width(8.dp))
                marks()
                Spacer(Modifier.weight(1f))
            } else {
                Text(
                    state.active?.title ?: "",
                    color = theme.ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = if (onBack != null) 12.dp else 4.dp),
                )
                marks()
                Spacer(Modifier.width(8.dp))
            }
            state.active?.let { conversation ->
                ControlCapsule {
                    // A room: who is in it.
                    if (state.participants.size > 1) Row(Modifier.padding(start = 10.dp), horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
                        for (p in state.participants.take(3)) {
                            Avatar(p.displayName, p.avatarColor, eu.chezmaurice.maurice.absoluteUrl(household.serverUrl, p.avatarUrl), size = 24.dp, modifier = Modifier.border(1.5.dp, theme.bg, CircleShape))
                        }
                    }
                    // What Carnet could keep from the exchange: never in a room, never for a guest.
                    if (state.participants.size <= 1 && member.role != eu.chezmaurice.core.model.Role.Guest) {
                        SuggestionsMark(conversation, drawerOpen = showSuggestions) { showSuggestions = true }
                    }
                    // The documents written beside the conversation, once there is one.
                    DocumentsButton(state.documents.orEmpty(), state.shownDocumentId, controller::showDocument)
                    // Adding someone turns the conversation into a room. Not for a guest, who knows no one here to add.
                    if (member.role != eu.chezmaurice.core.model.Role.Guest) Box(Modifier.size(CONTROL).clickable(role = androidx.compose.ui.semantics.Role.Button) { showAdd = true }, contentAlignment = Alignment.Center) {
                        Icon(DomainGlyphs.of("person.badge.plus"), L("chat.add_someone_help"), tint = theme.inkSoft, modifier = Modifier.size(20.dp))
                    }
                    Box(Modifier.size(CONTROL).clickable(role = androidx.compose.ui.semantics.Role.Button) { showDetails = true }, contentAlignment = Alignment.Center) {
                        Icon(eu.chezmaurice.ui.DomainGlyphs.of("ellipsis"), L("chat.details"), tint = theme.inkSoft, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        if (showDetails) DetailsSheet(state, member, household.serverUrl, controller) { showDetails = false }
        if (showAdd) AddParticipantSheet(state, member, household.serverUrl, controller) { showAdd = false }
        state.activeId?.takeIf { showSuggestions }?.let { id ->
            // An entry opened in the Carnet section from the drawer: the drawer leaves with it.
            CompositionLocalProvider(eu.chezmaurice.maurice.sections.LocalEntryOpened provides { showSuggestions = false }) {
                SuggestionsDrawer(id, controller, household.serverUrl) { showSuggestions = false }
            }
        }
        reporting?.let { id -> ReportDialog(id, controller) { reporting = null } }
        reportingReply?.let { id -> AiReplyReportDialog(id, controller) { reportingReply = null } }

        val threadDocuments = remember(state.documents, controller) { ThreadDocuments(state.documents, controller::showDocument) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CompositionLocalProvider(LocalThreadDocuments provides threadDocuments) { when {
                state.loadingMessages -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(24.dp), color = theme.inkMute, strokeWidth = 2.dp)
                // A room whose only lines are events (someone added, an item put on
                // the table) is a thread already, not the empty page.
                // So is a conversation held from an entry: its card heads the thread.
                state.messages.isEmpty() && state.lines.isEmpty() && state.activeEntry == null && !hasLive -> {
                    // A conversation of a domain or a companion greets with it; it is
                    // armed before the first send, bound after.
                    val bound = LocalDomains.current?.state?.collectAsState()?.value?.row(state.mauriceId)
                    if (bound != null) DomainGreeting(bound, member.id, Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()))
                    else Greeting(member, Modifier.align(Alignment.Center))
                }
                else -> ChatThread(
                    scroll = scroll,
                    conversation = state.activeId,
                    messages = state.messages,
                    memberId = member.id,
                    turnLive = hasLive || state.turnRunning,
                    rowsAfter = (if (hasLive || state.othersSummoned) 1 else 0) + (if (state.messages.isEmpty() && (state.lines.isNotEmpty() || state.activeEntry != null)) 1 else 0),
                ) {
                    // What happened in the room besides what was said, each line where
                    // its date puts it: inside the row of the message it comes before
                    // (after the last one, for the newest), so the rows stay the messages.
                    val openTable: () -> Unit = { trayOpenRequest += 1 }
                    // Held from a garden entry (Carnet's Maurice button): the entry's
                    // card heads the thread, its subject, and stays there. Before
                    // anything is said, a long press lets it go.
                    val head: @Composable () -> Unit = {
                        state.activeEntry?.let { entry ->
                            val tray = LocalComposer.current
                            HeldEntryCard(entry, household.serverUrl, onRelease = if (state.messages.isEmpty()) ({
                                // The conversation is then held from nothing, and the fiche leaves its context.
                                blockScope.launch { if (controller.releaseEntry()) tray?.reload() }
                            }) else null)
                        }
                    }
                    if (state.messages.isEmpty() && (state.lines.isNotEmpty() || state.activeEntry != null)) item(key = "lines") {
                        head()
                        RoomLines(state.lines, member.id, household.serverUrl, openTable)
                    }
                    itemsIndexed(state.messages, key = { _, it -> it.id }) { index, message ->
                        val last = message.id == state.messages.lastOrNull()?.id
                        if (index == 0) head()
                        RoomLines(state.lines.before(index, state.messages), member.id, household.serverUrl, openTable)
                        MessageRow(
                            message, household.serverUrl, mine = message.authorId == member.id,
                            onRegenerate = if (last && message.isAssistant && !hasLive) controller::regenerate else null,
                            // As on iOS: offered in a 1:1 thread that ends with the member's own message.
                            onReplay = if (last && !message.isAssistant && message.authorId == member.id && !hasLive &&
                                !state.turnRunning && state.participants.size <= 1 &&
                                // A question still under its local id is offered only when it never left.
                                (!message.id.startsWith("local-") || message.id == state.unsentId)) controller::regenerate else null,
                            author = if (state.participants.size > 1) state.participants.firstOrNull { it.memberId == message.authorId } else null,
                            trail = state.trails[message.id].orEmpty(),
                            accent = memberAccent(member.avatarColor),
                            onSendText = { controller.send(it) },
                            decideFact = controller::decideFact,
                            onReport = { reporting = message.id },
                            onReportReply = if (message.isAssistant && !message.id.startsWith("local-")) ({ reportingReply = message.id }) else null,
                            onBlock = { message.authorId?.let { blockScope.launch { controller.block(it) } } },
                        )
                        if (last) RoomLines(state.lines.before(state.messages.size, state.messages), member.id, household.serverUrl, openTable)
                    }
                    // The reply being written.
                    if (hasLive) item(key = "live") { LiveReply(controller, household.serverUrl) }
                    // Someone else summoned Maurice here; his reply is on its way.
                    else if (state.othersSummoned) item(key = "summoned") {
                        Column(COLUMN.padding(vertical = 10.dp)) { ActivityLine(Streaming(thinking = true)) }
                    }
                }
            } }
        }

        // This household does not answer, while another one does: said in its own words rather than
        // as a network hiccup or a gateway's error page.
        if (eu.chezmaurice.maurice.sections.LocalHouseholdSilent.current) Text(
            L("household.silent.notice"), fontSize = 12.sp, color = theme.inkSoft,
            modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 4.dp).fillMaxWidth()
                .clip(RoundedCornerShape(14.dp)).background(theme.surfaceAlt).padding(horizontal = 12.dp, vertical = 6.dp),
        ) else state.error?.let { error ->
            val strings = LocalStrings.current
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (strings.has(error)) strings(error) else error, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = controller::dismissError, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }

        // What Maurice reads with this conversation's turns.
        val composer = LocalComposer.current
        var trayOpen by remember(state.activeId) { mutableStateOf(false) }
        // A line about the table opens the tray, where the item is.
        LaunchedEffect(trayOpenRequest) { if (trayOpenRequest > 0) trayOpen = true }
        // A room asks, at every item added, whether it goes on the table; its
        // opener may take anything off it. The table follows the socket.
        val isRoom = state.participants.size > 1
        val iOpened = state.participants.any { it.memberId == member.id && it.role == "owner" }
        LaunchedEffect(composer, isRoom, iOpened) { composer?.setRoom(isRoom, iOpened) }
        LaunchedEffect(composer, state.table) { state.table?.let { composer?.setTable(it) } }
        if (composer != null) eu.chezmaurice.maurice.composer.ShareAskDialog(composer)
        var addingContext by remember { mutableStateOf(false) }
        var showTools by remember { mutableStateOf(false) }
        val composerState = composer?.state?.collectAsState()?.value
        val hasContext = composerState?.hasContext == true
        val releaseScope = rememberCoroutineScope()
        // + → Files: anything the device holds, as iOS's importer takes any item.
        val pickFile = rememberFilePicker(multiple = false, mimeTypes = emptyList()) { files ->
            val file = files.firstOrNull() ?: return@rememberFilePicker
            releaseScope.launch { composer?.addUploaded(file) }
        }
        val canDictate by controller.canDictate.collectAsState()
        // Asked again when the member's answer to the AI providers changes: the server offers
        // dictation only after their yes, and the first question goes out before it, on a first
        // launch, which left the composer without its microphone until the app was restarted.
        val dictationConsent = LocalAiConsent.current?.state?.collectAsState()?.value
        LaunchedEffect(controller, dictationConsent?.record) { controller.probeDictation() }
        // Nothing goes to Maurice without a yes to the AI providers; after a
        // no, the banner says why, one tap from changing it. Posting to the
        // people of a room stays open.
        val aiConsent = LocalAiConsent.current
        val consent = aiConsent?.state?.collectAsState()?.value
        if (consent?.providerToChoose == true) {
            eu.chezmaurice.maurice.consent.ProviderToChooseBanner(
                owner = member.role == eu.chezmaurice.core.model.Role.Admin, onChoose = { aiConsent.postponeProvider(false) },
                modifier = Modifier.padding(horizontal = 12.dp).padding(top = 8.dp),
            )
        } else if (consent?.declined == true) {
            AiDeclinedBanner(onReview = aiConsent::review, modifier = Modifier.padding(horizontal = 12.dp).padding(top = 8.dp))
        }
        // Received read-only from another household: no composer, the band and a way on.
        val receivedFrom = state.activeReceivedFrom
        if (receivedFrom != null) ReceivedBand(receivedFrom, memberAccent(member.avatarColor), onContinue = { controller.startFromReceived() })
        else Composer(
            mayAskMaurice = consent?.mayUseAI != false,
            streaming = state.turnRunning,
            canDictate = canDictate,
            transcribe = controller::transcribe,
            dictationOffer = controller.dictationOffer.collectAsState().value,
            liveDictation = controller::liveDictation,
            readArticle = controller::readArticle,
            room = state.participants.size > 1,
            accent = memberAccent(member.avatarColor),
            onPost = { text, images, links, _ -> scroll.sent(); controller.send(text, images = images, summon = false, links = links) },
            onSend = { text, images, links, takeBack ->
                val send = { scroll.sent(); controller.send(text, images = images, onNotSent = takeBack, links = links) }
                // A document being changed by hand is saved first: Maurice writes in the one its asker holds.
                if (beforeAsking == null) send() else releaseScope.launch { if (beforeAsking()) send() else takeBack() }
            },
            onShareArticle = { text, links -> scroll.sent(); controller.send(text, summon = false, links = links) },
            serverUrl = household.serverUrl,
            onStop = controller::stop,
            modelPill = { ModelPill(state.mauriceId, enabled = !state.turnRunning) },
            onAddContext = if (composer != null) ({ trayOpen = true; addingContext = true }) else null,
            onOpenTools = if (composer != null && state.activeId != null) ({ showTools = true }) else null,
            onAddFile = if (composer != null) pickFile else null,
            hasContext = hasContext,
            trayOpen = trayOpen,
            onToggleTray = { trayOpen = !trayOpen },
            onSent = { trayOpen = false },
            tray = {
                if (trayOpen && composer != null) ContextTray(composer, onDone = { trayOpen = false }, onAddMore = { addingContext = true }, modifier = Modifier.padding(bottom = 8.dp), maxHeight = 300.dp)
            },
            // The app's sections, on the home screen only: a conversation not begun.
            footer = {
                if (state.messages.isEmpty() && state.lines.isEmpty() && !hasLive) {
                    val unseen = LocalDomains.current?.state?.collectAsState()?.value?.unseen ?: 0
                    eu.chezmaurice.maurice.sections.SectionBar(proposals = unseen, dot = memberAccent(member.avatarColor))
                }
            },
        )
        if (composer != null) {
            if (addingContext) AddContextSheet(composer) { addingContext = false }
            val id = state.activeId
            if (showTools && id != null) ConversationToolsSheet(id, composer) { showTools = false }
        }
    }
}

/**
 * Where the composer would be, in a conversation received read-only from
 * another household with an entry given here (specs/cross-household-share.md,
 * E; `ReceivedConversationBand`): where it came from, and the way to go on
 * talking — a new conversation held from the same entry.
 */
@Composable
private fun ReceivedBand(household: String, accent: Color, onContinue: () -> Unit) {
    val theme = LocalMauriceTheme.current
    Column(
        Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(theme.surface)
            .border(0.5.dp, theme.rule, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(DomainGlyphs.of("tray.full"), null, tint = theme.ink, modifier = Modifier.size(15.dp))
            Text(if (household.isEmpty()) L("chat.received.band_unnamed") else L("chat.received.band", household), fontSize = 13.sp, color = theme.ink)
        }
        Row(
            Modifier.clickable(onClick = onContinue), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val tint = legible(accent, theme.isDark)
            Icon(DomainGlyphs.of("bubble.left.and.bubble.right"), null, tint = tint, modifier = Modifier.size(15.dp))
            Text(L("chat.received.continue"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
        }
    }
}

@Composable
private fun Greeting(member: Member, modifier: Modifier) {
    val theme = LocalMauriceTheme.current
    // iOS EmptyState: the hat in full ink, the greeting in a serif italic, a line of small type under it.
    Column(modifier.padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        BoaterHat(size = 36.dp, color = theme.ink)
        Text(
            L("chat.greeting", member.displayName), color = theme.ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            fontFamily = FontFamily.Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 32.sp, lineHeight = 38.sp,
        )
        Text(L("chat.new_conversation_hint"), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, letterSpacing = 0.5.sp, color = theme.inkMute)
    }
}

/** The reading column: as on iOS, prose is kept to a comfortable width. */
private val COLUMN = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp)

@Composable
private fun MessageRow(
    message: Message,
    serverUrl: String,
    mine: Boolean,
    onRegenerate: (() -> Unit)?,
    onReplay: (() -> Unit)?,
    /** In a room, who wrote it — named, in their colour. */
    author: Participant? = null,
    /** The tools this reply used, if it was watched in this session. */
    trail: List<ToolStep> = emptyList(),
    accent: Color = Color.Unspecified,
    onSendText: (String) -> Unit = {},
    decideFact: suspend (String, Boolean) -> String? = { _, _ -> null },
    /** Report / block — offered on others' messages in a room. */
    onReport: () -> Unit = {},
    onBlock: () -> Unit = {},
    /** Report a reply of Maurice's (`ai_reply`): to the household's admin. */
    onReportReply: (() -> Unit)? = null,
) {
    val theme = LocalMauriceTheme.current
    if (message.isAssistant) {
        val blocks = message.data.orEmpty()
        Column(COLUMN.padding(vertical = 10.dp)) {
            TurnSummaryLine(trail, blocks, serverUrl, running = false)
            MessagePieces(remember(message.content, blocks) { Snippet.pieces(withoutReviewFooter(message.content, blocks)) }, serverUrl, theme.surface)
            val cards = blocks.answerCards()
            if (cards.isNotEmpty()) AnswerCards(cards, serverUrl, accent, onSend = onSendText, decideFact = decideFact)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                CopyButton(message.content)
                if (onRegenerate != null) {
                    IconButton(onClick = onRegenerate, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Refresh, L("chat.regenerate"), tint = theme.inkMute, modifier = Modifier.size(18.dp))
                    }
                }
                // Any reply of Maurice's can be reported, private conversations included.
                if (onReportReply != null) {
                    IconButton(onClick = onReportReply, modifier = Modifier.size(32.dp)) {
                        Icon(FlagIcon, L("report.ai.title"), tint = theme.inkMute, modifier = Modifier.size(15.dp))
                    }
                }
                // What the turn cost, when the member turned the meter on in Settings.
                val showCost = LocalTurnCost.current?.on?.collectAsState()?.value == true
                if (showCost) message.usage?.let { TurnUsageFooter(it) }
            }
        }
    } else {
        // As on iOS: every human's message sits on the right; Maurice's reply
        // is the text on the page. In a room the sender is named above.
        Column(COLUMN.padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
            // The addresses of the message drawn as cards: they stand after the
            // bubble, on its side, and the shared article they stand for leaves its text.
            val links = message.links.orEmpty()
            val carded = remember(links) { links.map { it.url }.toSet() }
            val pieces = remember(message.content, carded) { Snippet.pieces(message.content).withoutCarded(carded) }
            val name: @Composable () -> Unit = {
                if (author != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(author.displayName, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = legible(hexColor(author.avatarColor), theme.isDark))
                }
            }
            // A message that is only an article its card covers has no bubble: the card, under its author's name.
            if (pieces.isEmpty() && links.isNotEmpty()) name()
            else Box {
                // Someone else's message in a room: a long press offers to report it or block its author.
                var safety by remember { mutableStateOf(false) }
                val others = author != null && !mine
                Column(
                    Modifier.widthIn(max = 560.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(theme.surfaceAlt)
                        .then(if (others) Modifier.combinedClickable(onClick = {}, onLongClick = { safety = true }) else Modifier)
                        .padding(horizontal = 15.dp, vertical = 11.dp)
                ) {
                    if (author != null) { name(); Spacer(Modifier.size(2.dp)) }
                    // What was pasted or shared rides as cards, as it did in the composer.
                    // In a room, @maurice stands out in its author's colour: that message called him.
                    MessagePieces(pieces, serverUrl, theme.bg, mention = author?.let { legible(hexColor(it.avatarColor), theme.isDark) })
                }
                if (author != null) DropdownMenu(expanded = safety, onDismissRequest = { safety = false }) {
                    DropdownMenuItem(text = { Text(L("report.message")) }, onClick = { safety = false; onReport() })
                    DropdownMenuItem(text = { Text(L("report.block", author.displayName), color = MaterialTheme.colorScheme.error) }, onClick = { safety = false; onBlock() })
                }
            }
            if (links.isNotEmpty()) {
                val openLink = eu.chezmaurice.maurice.composer.rememberLinkOpener(LocalComposer.current)
                for (card in links) eu.chezmaurice.maurice.composer.LinkCardView(card, serverUrl, modifier = Modifier.padding(top = 6.dp)) { openLink(card) }
            }
            // No reply followed (an error, a stop before any word): play the turn again.
            if (onReplay != null) {
                Row(
                    Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onReplay).padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Refresh, null, tint = theme.inkMute, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.size(5.dp))
                    Text(L("chat.regenerate"), fontSize = 12.sp, color = theme.inkMute)
                }
            }
        }
    }
}

/**
 * A message's text and the cards it carries (a long paste, a shared
 * article), in the order they come — wherever they sit, whoever wrote it,
 * as ReplyDocument draws them.
 */
@Composable
private fun MessagePieces(pieces: List<Piece>, serverUrl: String, cardBackground: Color, mention: Color? = null) {
    val uri = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (piece in pieces) when (piece) {
            is Piece.Text -> SelectionContainer { ReplyText(piece.text, serverUrl, mention = mention) }
            is Piece.Card -> when (val card = piece.snippet) {
                is Snippet.Paste -> SnippetCard(L("pasted.title"), if (card.lines == 1) L("pasted.one_line") else L("pasted.lines", card.lines), onRemove = null, loading = false, background = cardBackground)
                is Snippet.Article -> SnippetCard(
                    card.title.ifEmpty { card.url },
                    listOf(card.source, if (card.wordCount == 0) L("article.link_only") else L("article.words", card.wordCount)).filter { it.isNotEmpty() }.joinToString(" · "),
                    onRemove = null, loading = false, background = cardBackground,
                    onOpen = card.url.takeIf { it.isNotEmpty() }?.let { u -> { uri.openUri(u) } },
                )
            }
        }
    }
}

/** A message's pieces without the shared articles a link card stands for (`linkCardURLs` in `ReplyText`). */
internal fun List<Piece>.withoutCarded(urls: Set<String>): List<Piece> =
    if (urls.isEmpty()) this else filterNot { it is Piece.Card && (it.snippet as? Snippet.Article)?.url in urls }

/**
 * The lines of a room that are not messages — "Anna put « Allotment » on the
 * table", "Anna added Ben": centred, small, between the messages
 * (`RoomEventLine`). A line about the table opens the context tray; one
 * about a document, the document.
 */
@Composable
private fun RoomLines(lines: List<RoomLine>, memberId: String, serverUrl: String, onOpenTable: () -> Unit) {
    if (lines.isEmpty()) return
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val documents = LocalThreadDocuments.current
    Column(COLUMN.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in lines) {
            // An entry of Carnet put on the table is a card: what everyone is talking about, in view.
            val card = line.entryCard
            if (card != null) { TableEntryCard(line, card, memberId, serverUrl); continue }
            val text = roomLineText(line, memberId) { key, args -> strings(key, *args) }
            if (text.isEmpty()) continue
            // A line about a document opens it, as long as it is there.
            val document = line.documentToOpen?.takeIf { documents?.has(it) == true }
            Row(
                Modifier.clip(CircleShape).background(theme.bg.copy(alpha = 0.6f)).border(0.5.dp, theme.rule, CircleShape)
                    .clickable(enabled = line.aboutTable || document != null) { if (document != null) documents?.open(document) else onOpenTable() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    DomainGlyphs.of(when (line.kind) {
                        "table_added" -> "tray.full"
                        "table_removed" -> "tray.and.arrow.up"
                        "joined" -> "person.badge.plus"
                        "document_added", "document_edited", "document_removed" -> "doc.text"
                        else -> "minus.circle"
                    }),
                    null, tint = theme.inkMute, modifier = Modifier.size(11.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(text, fontSize = 11.5.sp, color = theme.inkMute, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * The garden entry a conversation is held from (Carnet's Maurice button), at
 * the head of its thread (`HeldEntryCard`): the conversation's subject, drawn
 * as a link's card, on the member's side. Tapped: Carnet — or, for an
 * article, a choice between the page in the browser and Carnet. [onRelease],
 * before anything is said: a long press takes it out of the conversation.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HeldEntryCard(entry: ConversationEntry, serverUrl: String, onRelease: (() -> Unit)?) {
    val card = LinkCard(
        url = entry.url.orEmpty(), title = entry.title,
        site = entry.site ?: L("suggest.kind.${entry.collection}"),
        description = entry.description.orEmpty(), image = entry.image,
    )
    val open = eu.chezmaurice.maurice.composer.rememberCardOpener(LocalComposer.current)
    val place = eu.chezmaurice.core.model.CarnetPlace(entry.ref, entry.webPath)
    var menu by remember { mutableStateOf(false) }
    Column(COLUMN.padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
        Box(
            Modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(
                onClick = { open(card, place) },
                onLongClick = if (onRelease != null) ({ menu = true }) else null,
            ),
        ) {
            eu.chezmaurice.maurice.composer.LinkCardView(card, serverUrl)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(L("chat.entry.release")) }, onClick = { menu = false; onRelease?.invoke() })
            }
        }
    }
}

/**
 * An entry of Carnet someone put on the room's table (`TableEntryCard`): who,
 * its cover, its title, what kind of thing it is. A tap opens it in the
 * member's own Carnet, after asking to add it when it is not there yet.
 */
@Composable
private fun TableEntryCard(line: RoomLine, item: RoomLine.Item, memberId: String, serverUrl: String) {
    val theme = LocalMauriceTheme.current
    val composer = LocalComposer.current
    val open = composer?.let { eu.chezmaurice.maurice.composer.rememberTableEntryOpener(it) }
    val shape = RoundedCornerShape(14.dp)
    val coverShape = RoundedCornerShape(6.dp)
    Column(
        Modifier.widthIn(max = 360.dp).fillMaxWidth().clip(shape).background(theme.bg).border(0.6.dp, theme.rule, shape)
            .clickable(enabled = open != null) { open?.invoke(item.key, item.title) }.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(DomainGlyphs.of("tray.full"), null, tint = theme.inkMute, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                if (line.actor?.id == memberId) L("table.card.by.you") else L("table.card.by", line.actor?.displayName ?: "?"),
                fontSize = 11.sp, color = theme.inkMute,
            )
        }
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(64.dp, 92.dp).clip(coverShape).background(theme.rule.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                val image = item.image?.takeIf { it.isNotEmpty() }?.let { if (it.startsWith("http")) it else serverUrl.trimEnd('/') + it }
                if (image != null) coil3.compose.AsyncImage(image, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.size(64.dp, 92.dp))
                else Icon(DomainGlyphs.of("books.vertical"), null, tint = theme.inkMute, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                item.collection?.let {
                    Text(L("suggest.kind.$it").uppercase(), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, letterSpacing = 0.5.sp, color = theme.inkMute)
                }
            }
        }
    }
}

/**
 * A room's line in words. Each sentence has its own form when "you" did it
 * or had it done to you: the verb agrees ("Vous avez posé", "Anna vous a
 * ajouté"). Empty for a kind this app does not know.
 */
internal fun roomLineText(line: RoomLine, memberId: String, words: (String, Array<Any?>) -> String): String {
    val byMe = line.actor?.id == memberId
    val who = line.actor?.displayName ?: "?"
    val title = line.data.item?.title.orEmpty()
    val member = line.data.member?.displayName ?: "?"
    val document = line.data.document?.title.orEmpty()
    return when (line.kind) {
        "document_added", "document_edited", "document_removed" ->
            if (byMe) words("event.${line.kind}.you", arrayOf(document)) else words("event.${line.kind}", arrayOf(who, document))
        "table_added", "table_removed" ->
            if (byMe) words("event.${line.kind}.you", arrayOf(title)) else words("event.${line.kind}", arrayOf(who, title))
        "joined", "removed" -> when {
            byMe -> words("event.${line.kind}.you", arrayOf(member))
            line.data.member?.id == memberId -> words("event.${line.kind}.toyou", arrayOf(who))
            else -> words("event.${line.kind}", arrayOf(who, member))
        }
        "left" -> if (byMe) words("event.left.you", emptyArray()) else words("event.left", arrayOf(who))
        else -> ""
    }
}

/** Report the message, or block its author — only in a room, on others' messages. */
@Composable
private fun CopyButton(text: String) {
    val theme = LocalMauriceTheme.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    IconButton(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(plainTextClip(text))
                copied = true
                delay(1_500)
                copied = false
            }
        },
        modifier = Modifier.size(32.dp),
    ) {
        Icon(
            if (copied) Icons.Default.Check else MauriceIcons.ContentCopy,
            contentDescription = L(if (copied) "chat.copied" else "chat.copy"),
            tint = theme.inkMute, modifier = Modifier.size(16.dp),
        )
    }
}

/**
 * The reply being written — the only part of the screen that reads each
 * token. The text is typed out at a steady pace rather than in bursts
 * (`StreamingRow.swift`): 120 characters a second once caught up, a third of
 * any backlog every tenth of a second. Once the turn is stored, it finishes
 * typing, then tells the controller the message can take its place.
 */
@Composable
private fun LiveReply(controller: ChatController, serverUrl: String) {
    val live by controller.live.collectAsState()
    val streaming = live ?: return
    val current by rememberUpdatedState(streaming)
    var shown by remember { mutableIntStateOf(0) }
    val isImage = streaming.text.trimStart().startsWith("![")

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val target = current.text.length
                val dt = if (last == 0L) 1.0 / 60 else minOf(0.25, (now - last) / 1e9)
                last = now
                if (shown < target) {
                    val behind = target - shown
                    shown = minOf(target, shown + maxOf(1, ((120.0 + behind * 3.0) * dt).toInt()))
                } else if (shown > target) {
                    shown = target // the text was replaced (an image, a resume)
                }
            }
            val done = current.finishedId
            if (done != null && (shown >= current.text.length || current.text.trimStart().startsWith("![")) ) {
                controller.revealed(done)
            }
        }
    }

    // The row never gets shorter while it is written (its activity line gives way to its first
    // words, a fragment reads as another kind of block): the thread would move with it.
    var floor by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Column(
        Modifier.onSizeChanged { if (it.height > floor) floor = it.height }
            .heightIn(min = with(density) { floor.toDp() }).then(COLUMN).padding(vertical = 10.dp),
    ) {
        if (streaming.steps.isNotEmpty() || streaming.data.isNotEmpty()) {
            val running = streaming.finishedId == null
            TurnSummaryLine(streaming.steps, streaming.data, serverUrl, running = running, now = if (running) activityLabel(streaming) else null)
        } else if (streaming.finishedId == null) ActivityLine(streaming)
        val visible = when {
            isImage -> streaming.text
            shown >= streaming.text.length && streaming.finishedId != null -> streaming.text
            else -> tidyPartialMarkdown(streaming.text.take(shown))
        }
        if (visible.isNotEmpty()) ReplyText(withoutReviewFooter(visible, streaming.data), serverUrl)
    }
}

/**
 * One line of what Maurice is doing: thinking, a tool, a lost connection —
 * then the pulse chosen in Settings (`TurnActivityRow` with no step yet).
 */
@Composable
private fun ActivityLine(streaming: Streaming) {
    val theme = LocalMauriceTheme.current
    val label = activityLabel(streaming) ?: return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
        Text(label, fontSize = 12.5.sp, color = theme.inkSoft, maxLines = 1)
        Spacer(Modifier.size(8.dp))
        ThinkingPulse(color = theme.inkSoft)
    }
}

/** What runs now: the tool at work, or the phase (thinking, reconnecting). */
@Composable
private fun activityLabel(streaming: Streaming): String? {
    val strings = LocalStrings.current
    val running = streaming.steps.filter { it.running }
    return when {
        streaming.reconnecting -> L("chat.activity.reconnecting")
        running.isNotEmpty() -> running.joinToString(" · ") { strings.toolLabel(it.tool, running = true) }
        streaming.imagePrompt != null -> streaming.imagePrompt
        streaming.thinking || streaming.text.isEmpty() -> L("chat.activity.thinking")
        else -> null
    }
}

/** What leaves the composer: the words, the photos (data URIs), the link cards, and what to call if it did not go. */
private typealias Outgoing = (String, List<String>, List<LinkCard>, () -> Unit) -> Unit

@Composable
private fun Composer(
    /** False after a no to the AI providers: nothing is sent to Maurice. */
    mayAskMaurice: Boolean,
    streaming: Boolean,
    canDictate: Boolean,
    transcribe: suspend (Recording) -> String?,
    /** What the household offers for dictation: who hears the recording, whether the words can be previewed. */
    dictationOffer: eu.chezmaurice.core.dictation.DictationCapability,
    /** The household's live stream, told the whole text heard so far. */
    liveDictation: ((String) -> Unit) -> eu.chezmaurice.core.dictation.LiveDictation?,
    readArticle: suspend (String, String?) -> Snippet.Article,
    room: Boolean,
    accent: Color,
    /** The words, the photos, the link cards, and what to call if they did not go: they come back to the field. */
    onPost: Outgoing,
    onSend: Outgoing,
    /** A page shared from another app, read: it goes into the thread as its card, Maurice silent. */
    onShareArticle: (String, List<LinkCard>) -> Unit = { _, _ -> },
    serverUrl: String = "",
    onStop: () -> Unit,
    /** The model of the conversation's Maurice, switchable. */
    modelPill: @Composable () -> Unit = {},
    onAddContext: (() -> Unit)? = null,
    onOpenTools: (() -> Unit)? = null,
    /** + → Files: a document from the device, filed in the library and added to the context. */
    onAddFile: (() -> Unit)? = null,
    hasContext: Boolean = false,
    trayOpen: Boolean = false,
    onToggleTray: () -> Unit = {},
    onSent: () -> Unit = {},
    /** The context tray, shown above the field when open. */
    tray: @Composable () -> Unit = {},
    /** Under the field, as long as it is empty. */
    footer: @Composable () -> Unit = {},
) {
    val theme = LocalMauriceTheme.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    // Photos ready to go: already upright, shrunk and encoded as JPEG.
    var photos by remember { mutableStateOf(listOf<ByteArray>()) }
    // Long pastes and shared articles, carried as cards above the field.
    var snippets by remember { mutableStateOf(listOf<Snippet>()) }
    var readingArticle by remember { mutableStateOf<String?>(null) }

    // An address written in the field gets its card under it, once the typing
    // pauses: the household's server reads the page.
    val linkStore = LocalComposer.current
    val linkState = linkStore?.state?.collectAsState()?.value
    LaunchedEffect(text) {
        if (linkStore == null || LinkCard.linksIn(text).isEmpty()) return@LaunchedEffect
        delay(400)
        linkStore.previewLinks(text)
    }

    // A share from another app lands here: its page read as an article, its
    // text in the field (or as a card if long), its photos attached.
    val shared by ShareInbox.pending.collectAsState()
    LaunchedEffect(shared) {
        val draft = ShareInbox.take() ?: return@LaunchedEffect
        // Taking the draft changes `shared`, which restarts this effect: the
        // work goes on in the composer's own scope, or it would be cancelled.
        scope.launch {
            draft.text?.let { if (Snippet.isLong(it)) snippets = snippets + Snippet.Paste(it) else text = it }
            if (draft.images.isNotEmpty()) {
                val ready = withContext(Dispatchers.Default) { draft.images.mapNotNull(::normalizeToJpeg) }
                photos = (photos + ready).take(PhotoSize.MAX_PHOTOS)
            }
            // A page: read, then put straight into the thread as its card —
            // Maurice silent, its text there for the question that follows.
            draft.url?.let { url ->
                readingArticle = draft.title ?: url
                val article = readArticle(url, draft.title)
                val address = article.url.ifEmpty { url }
                val card = linkStore?.linkCard(address) ?: LinkCard.bare(address)
                readingArticle = null
                onShareArticle(Snippet.compose("", listOf(article)), listOf(card))
            }
        }
    }
    val pick =rememberPhotoPicker(PhotoSize.MAX_PHOTOS - photos.size) { picked ->
        scope.launch {
            val ready = withContext(Dispatchers.Default) { picked.mapNotNull(::normalizeToJpeg) }
            photos = (photos + ready).take(PhotoSize.MAX_PHOTOS)
        }
    }
    // The system camera, for one photo: upright and shrunk as a picked one is.
    val camera = rememberCamera { shot ->
        scope.launch {
            val ready = withContext(Dispatchers.Default) { normalizeToJpeg(shot) } ?: return@launch
            photos = (photos + ready).take(PhotoSize.MAX_PHOTOS)
        }
    }
    // + → Paste Image: the clipboard's image beside the pending photos, through
    // the same normalisation as the picker and the camera.
    val imageClipboard = rememberImageClipboard()
    var clipboardHasImage by remember { mutableStateOf(false) }
    fun pasteImage() {
        scope.launch {
            val bytes = imageClipboard.read() ?: return@launch
            val ready = withContext(Dispatchers.Default) { normalizeToJpeg(bytes) } ?: return@launch
            photos = (photos + ready).take(PhotoSize.MAX_PHOTOS)
        }
    }
    // Dictation: the recording, then the household's Whisper; the words join the field.
    val recorder = rememberRecorder()
    var recording by remember { mutableStateOf(false) }
    var transcribing by remember { mutableStateOf(false) }
    // Send pressed while the words are on their way: send once they are in.
    var sendAfterTranscript by remember { mutableStateOf<Outgoing?>(null) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }

    val canSend = text.isNotBlank() || photos.isNotEmpty() || snippets.isNotEmpty()
    fun submit(to: Outgoing) {
        if (transcribing) { sendAfterTranscript = to; return }
        if (!canSend || readingArticle != null) return
        val typed = text
        val attached = photos
        val cards = snippets
        // The cards of the addresses written, less those taken back; an article
        // still riding as a snippet goes with its own.
        val linkCards = linkState?.cardsToSend(text, snippets.filterIsInstance<Snippet.Article>().map { it.url }.filter { it.isNotEmpty() }).orEmpty()
        linkStore?.linksSent()
        to(Snippet.compose(text.trim(), snippets), photos.map(PhotoSize::dataUri), linkCards) {
            // Not sent — no conversation could be made for it, or ⏹ came first:
            // the question goes back in the field, unless another has been
            // started there meanwhile.
            if (text.isEmpty() && photos.isEmpty() && snippets.isEmpty()) {
                text = typed; photos = attached; snippets = cards
            }
        }
        onSent()
        text = ""
        photos = emptyList()
        snippets = emptyList()
    }
    fun send() { if (!streaming && mayAskMaurice) submit(onSend) }
    fun post() = submit(onPost)
    // A room has one button (20 December 2026): what is sent goes to its people, and to Maurice
    // too when the message calls him — @maurice. Someone who said no to the AI providers still
    // writes to the others; a call waits while Maurice is answering.
    val calls = room && mayAskMaurice && eu.chezmaurice.core.chat.MauriceMention.summons(text)
    fun sendInRoom() { if (calls) send() else post() }

    // The live way of dictating: the household writes while the member speaks, into the field after
    // what was there; at the stop the whole recording is heard once more, and that text stays.
    val dictationStore = eu.chezmaurice.maurice.sections.LocalTipStore.current
    var live by remember { mutableStateOf<eu.chezmaurice.core.dictation.LiveDictation?>(null) }
    var beforeDictation by remember { mutableStateOf("") }
    var choosingDictation by remember { mutableStateOf(false) }
    fun withDictated(words: String) = if (beforeDictation.isBlank()) words else beforeDictation.trimEnd() + " " + words
    DisposableEffect(Unit) { onDispose { live?.cancel() } }

    fun stopDictation() {
        val clip = recorder.stop()
        val stream = live
        live = null
        recording = false
        if (clip == null) { stream?.cancel(); if (stream != null) text = beforeDictation; return }
        transcribing = true
        scope.launch {
            if (stream == null) {
                val words = transcribe(clip)
                if (!words.isNullOrBlank()) text = if (text.isBlank()) words else text.trimEnd() + " " + words
            } else {
                // Two passes. The live text was a preview: a model that writes as it hears must
                // punctuate at every pause. The whole recording's text is the one that stays; the
                // live one stands in if the server could not.
                val whole = async { transcribe(clip) }
                val previewed = stream.finish()
                val words = whole.await() ?: previewed
                text = if (words.isNullOrBlank()) beforeDictation else withDictated(words)
            }
            transcribing = false
            sendAfterTranscript?.let { to -> sendAfterTranscript = null; submit(to) }
        }
    }
    val askMic = rememberMicPermission { granted ->
        if (!granted) return@rememberMicPermission
        if (dictationOffer.realtime && DictationMode.of(dictationStore) == DictationMode.Live) {
            beforeDictation = text
            val stream = liveDictation { heard -> if (recording) text = withDictated(heard) }
            if (recorder.start(onPcm = stream?.let { s -> { chunk -> s.feed(chunk) } })) { live = stream; recording = true }
            else stream?.cancel()
        } else if (recorder.start()) recording = true
    }
    /** The microphone was asked for: the first time, where the household offers two ways, the member chooses before anything listens. */
    fun askThenDictate() {
        if (dictationOffer.realtime && DictationMode.of(dictationStore) == null) choosingDictation = true else askMic()
    }
    if (choosingDictation) DictationChoiceSheet(dictationOffer, chosen = null, onDismiss = { choosingDictation = false }) { mode ->
        DictationMode.set(dictationStore, mode)
        choosingDictation = false
        askMic()
    }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
        tray()
        // One bubble, as on iOS: what rides along, the field, and the actions
        // under it — the field has the bubble's whole width.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(theme.surface)
                .border(0.5.dp, theme.rule, RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (snippets.isNotEmpty() || readingArticle != null) {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    readingArticle?.let { SnippetCard(it, L("article.reading"), onRemove = null, background = theme.bg) }
                    snippets.forEachIndexed { i, snippet ->
                        val (title, caption) = when (snippet) {
                            is Snippet.Paste -> L("pasted.title") to if (snippet.lines == 1) L("pasted.one_line") else L("pasted.lines", snippet.lines)
                            is Snippet.Article -> snippet.title.ifEmpty { snippet.url } to listOf(
                                snippet.source,
                                if (snippet.wordCount == 0) L("article.link_only") else L("article.title") + " · " + L("article.words", snippet.wordCount),
                            ).filter { it.isNotEmpty() }.joinToString(" · ")
                        }
                        SnippetCard(title, caption, onRemove = { snippets = snippets.filterIndexed { j, _ -> j != i } }, background = theme.bg)
                    }
                }
            }
            if (photos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    itemsIndexed(photos) { index, photo ->
                        PhotoThumb(photo) { photos = photos.filterIndexed { i, _ -> i != index } }
                    }
                }
            }
            // About two lines tall, growing to ten before it scrolls.
            // `kComposerFont` on iOS: 18.5 in the hand.
            val style = TextStyle(fontSize = if (eu.chezmaurice.ui.LocalHandheld.current) 18.5.sp else 17.sp, color = theme.ink)
            // The field's own value, for its caret and an input method's
            // composition (Enter must not send while one is under way);
            // `text` stays the draft, and the field follows it when it is set
            // from elsewhere — a share, dictation, a send.
            val shown = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
            val mention = legible(accent, theme.isDark)
            // « @ » being typed in a room: Maurice is offered, one touch writes his name.
            val typing = if (room && shown.selection.collapsed) eu.chezmaurice.core.chat.MauriceMention.typing(shown.text, shown.selection.start) else null
            if (typing != null) Text(
                "@maurice", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = mention,
                modifier = Modifier.padding(bottom = 6.dp).clip(CircleShape).background(theme.surfaceAlt).border(0.5.dp, theme.rule, CircleShape)
                    .clickable {
                        val (completed, caret) = eu.chezmaurice.core.chat.MauriceMention.complete(shown.text, typing)
                        text = completed
                        field = TextFieldValue(completed, TextRange(caret))
                    }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            BasicTextField(
                value = shown,
                onValueChange = { new ->
                    // A long paste leaves the field for a card, as on iOS.
                    val paste = Snippet.insertion(text, new.text)
                    if (paste != null) {
                        snippets = snippets + Snippet.Paste(paste.first)
                        text = paste.second
                        field = TextFieldValue(paste.second, TextRange(paste.second.length))
                    } else {
                        text = new.text
                        field = new
                    }
                },
                // While the household writes what it hears, the field is its own.
                readOnly = live != null,
                textStyle = style,
                // @maurice in the member's colour, as mentions are everywhere: it is what calls him.
                visualTransformation = if (room) remember(mention) { MentionColour(mention) } else androidx.compose.ui.text.input.VisualTransformation.None,
                cursorBrush = SolidColor(theme.ink),
                minLines = 2,
                maxLines = 10,
                decorationBox = { inner ->
                    Box(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                        if (text.isEmpty()) Text(L(if (room) "chat.composer.placeholder_room" else "chat.composer.placeholder"), style = style.copy(color = theme.inkMute))
                        inner()
                    }
                },
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                    // Enter sends from a hardware keyboard, Shift-Enter breaks
                    // the line; an on-screen keyboard's Enter still breaks it
                    // (ComposerEnter.kt, maurice-android#3).
                    if (event.type != KeyEventType.KeyDown || (event.key != Key.Enter && event.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
                    val action = enterAction(
                        hardware = event.isFromHardwareKeyboard(),
                        composing = shown.composition != null,
                        ctrl = event.isCtrlPressed,
                        shift = event.isShiftPressed,
                        alt = event.isAltPressed,
                        room = room,
                        // Words still being transcribed count: the send waits for them.
                        canSend = canSend || transcribing,
                        canAskMaurice = !streaming && mayAskMaurice,
                        callsMaurice = calls,
                    )
                    when (action) {
                        EnterAction.Pass -> return@onPreviewKeyEvent false
                        EnterAction.Swallow -> {}
                        EnterAction.NewLine -> {
                            val s = shown.selection
                            val broken = shown.text.replaceRange(s.min, s.max, "\n")
                            text = broken
                            field = TextFieldValue(broken, TextRange(s.min + 1))
                        }
                        EnterAction.AskMaurice -> send()
                        EnterAction.PostToRoom -> sendInRoom()
                    }
                    true
                },
            )
            // The cards of the addresses written, under the text: what the message
            // will go with. The ✕ takes one back from this message; the address stays.
            if (linkState != null) for (url in LinkCard.linksIn(text)) {
                if (url in linkState.dismissedLinks) continue
                val card = linkState.linkCards[url] ?: continue
                Box(Modifier.padding(top = 6.dp)) {
                    eu.chezmaurice.maurice.composer.LinkCardView(card, serverUrl, coverHeight = 130.dp)
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                            .background(theme.ink.copy(alpha = 0.7f)).clickable { linkStore.dismissLink(url) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.Close, null, tint = theme.bg, modifier = Modifier.size(12.dp)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // One + for everything that adds to the turn: a photo, context, the conversation's tools.
                Box {
                    var menu by remember { mutableStateOf(false) }
                    // Whether there is an image to paste is read as the menu opens.
                    // A Box, not an IconButton: that one is drawn 48 dp wide whatever size it is given,
                    // and its round spilled over its neighbour's.
                    val canAdd = !recording && !streaming
                    Box(
                        Modifier.size(CONTROL).control().clickable(enabled = canAdd, role = androidx.compose.ui.semantics.Role.Button) { clipboardHasImage = imageClipboard.hasImage(); menu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Add, L("composer.add"), tint = theme.inkSoft.copy(alpha = if (canAdd) 1f else 0.38f))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (camera != null) DropdownMenuItem(
                            text = { Text(L("composer.camera")) }, enabled = photos.size < PhotoSize.MAX_PHOTOS,
                            leadingIcon = { Icon(DomainGlyphs.of("camera"), null, Modifier.size(18.dp)) }, onClick = { menu = false; camera() },
                        )
                        DropdownMenuItem(
                            text = { Text(L("composer.photo")) }, enabled = photos.size < PhotoSize.MAX_PHOTOS,
                            leadingIcon = { Icon(MauriceIcons.Photo, null, Modifier.size(18.dp)) }, onClick = { menu = false; pick() },
                        )
                        if (onAddFile != null) DropdownMenuItem(
                            text = { Text(L("composer.file")) },
                            leadingIcon = { Icon(DomainGlyphs.of("folder"), null, Modifier.size(18.dp)) }, onClick = { menu = false; onAddFile() },
                        )
                        // Only while the clipboard holds an image: never a paste that would do nothing.
                        if (clipboardHasImage && photos.size < PhotoSize.MAX_PHOTOS) DropdownMenuItem(
                            text = { Text(L("composer.paste_image")) },
                            leadingIcon = { Icon(MauriceIcons.ContentPaste, null, Modifier.size(18.dp)) }, onClick = { menu = false; pasteImage() },
                        )
                        // What rides with this message above, what the conversation reads and uses below.
                        if (onAddContext != null || onOpenTools != null) HorizontalDivider(color = theme.rule)
                        if (onAddContext != null) DropdownMenuItem(
                            text = { Text(L("chat.add_context")) },
                            leadingIcon = { Icon(DomainGlyphs.of("text.badge.plus"), null, Modifier.size(18.dp)) }, onClick = { menu = false; onAddContext() },
                        )
                        if (onOpenTools != null) DropdownMenuItem(
                            text = { Text(L("chat.tools_title")) },
                            leadingIcon = { Icon(DomainGlyphs.of("wrench.adjustable"), null, Modifier.size(18.dp)) }, onClick = { menu = false; onOpenTools() },
                        )
                    }
                }
                // Once context is attached, the suitcase shows it and opens the tray.
                if (hasContext) Box(
                    Modifier.size(CONTROL).control().clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleTray),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(DomainGlyphs.of("suitcase"), L("chat.review_context"), tint = if (trayOpen) legible(accent, theme.isDark) else theme.inkSoft, modifier = Modifier.size(20.dp))
                }
                // The pill takes the room the buttons leave and shortens its name: in a room
                // there are two of them to the right, and neither may be pushed off the row.
                val fill = legible(accent, theme.isDark)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    modelPill()
                    // The mention is typed: said in the member's colour, before the message leaves.
                    if (calls && !recording) Text(L("chat.composer.maurice_called"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fill, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
                    // While listening, the gap up to the mic carries what it hears.
                    if (recording) LevelMeter(recorder, legible(accent, theme.isDark), Modifier.weight(1f).height(32.dp).padding(horizontal = 6.dp))
                }
                if (canDictate || recording) {
                    Box(
                        Modifier.size(CONTROL).control().clickable(enabled = !transcribing) { if (recording) stopDictation() else askThenDictate() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (transcribing) CircularProgressIndicator(Modifier.size(18.dp), color = theme.inkSoft, strokeWidth = 2.dp)
                        else Icon(MauriceIcons.Mic, L(if (recording) "chat.dictate_stop" else "chat.dictate"), tint = if (recording) legible(accent, theme.isDark) else theme.inkSoft)
                    }
                }
                // ➤ on the member's colour, muted while there is nothing to send; ⏹ while Maurice answers.
                // A dark colour is lifted on a dark ground, or the rounds melt into the field.
                // In a room it is the only button, and what it sends goes to the people there
                // unless the message calls Maurice; ⏹ shows while he answers and nothing else can leave.
                val stops = streaming && (!room || calls || !canSend)
                val enabled = stops || if (room) canSend else (canSend && mayAskMaurice)
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(CONTROL).alpha(if (enabled) 1f else 0.35f).clip(CircleShape).background(fill)
                            .clickable(enabled = enabled) { if (stops) onStop() else if (room) sendInRoom() else send() },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (stops) Box(Modifier.size(13.dp).clip(RoundedCornerShape(3.dp)).background(Color.White))
                        else Icon(DomainGlyphs.of("arrow.up"), L(if (room) "chat.send_room" else "chat.send"), tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    // The first time in a room: who hears what is sent, and how Maurice is called.
                    if (room) eu.chezmaurice.maurice.sections.FirstUseTipBubble(eu.chezmaurice.maurice.sections.FirstUseTip.Room, isActive = true, above = true)
                }
            }
        }
        // Under the bubble, while nothing is being written (the app's sections, on the home screen).
        if (text.isEmpty() && photos.isEmpty() && snippets.isEmpty() && !trayOpen && !recording) footer()
    }
}

/**
 * A member's colour, lifted on dark grounds so that a name stays readable and
 * a fill stands off the page. A colour already lifted comes back as it is: the
 * member's accent is lifted where it is provided, and again by those who draw
 * with it.
 */
internal fun legible(color: Color, onDark: Boolean): Color {
    if (!onDark || color.luminance() >= LEGIBLE) return color
    var share = 0.45f
    var lifted = lerp(color, Color.White, share)
    // The darkest colours need more than the usual share to clear the bar.
    while (lifted.luminance() < LEGIBLE && share < 1f) { share += 0.05f; lifted = lerp(color, Color.White, share) }
    return lifted
}

private const val LEGIBLE = 0.25f

/**
 * The colour a member's screens draw with — fills, tints, marks: their own,
 * lifted once on a dark ground, where a dark colour would leave all of them
 * without contrast.
 */
@Composable
fun memberAccent(hex: String?): Color = legible(hexColor(hex), LocalMauriceTheme.current.isDark)

/**
 * The voice's loudness as bars running right to left, newest by the mic —
 * `DictationWaveform` — with the time recorded.
 */
@Composable
private fun LevelMeter(recorder: Recorder, color: Color, modifier: Modifier) {
    val theme = LocalMauriceTheme.current
    var levels by remember { mutableStateOf(List(48) { 0f }) }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(recorder) {
        var ticks = 0
        while (true) {
            delay(50)
            levels = levels.drop(1) + recorder.level().coerceIn(0f, 1f)
            if (++ticks % 20 == 0) seconds++
        }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).height(28.dp)) {
            val step = size.width / levels.size
            levels.forEachIndexed { i, level ->
                val h = maxOf(3f, level * size.height)
                drawRoundRect(
                    color.copy(alpha = 0.4f + 0.5f * i / levels.size),
                    topLeft = androidx.compose.ui.geometry.Offset(i * step + step * 0.2f, (size.height - h) / 2),
                    size = androidx.compose.ui.geometry.Size(step * 0.6f, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(step * 0.3f),
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", fontSize = 13.sp, color = theme.inkSoft, fontFamily = FontFamily.Monospace)
    }
}

/** A paste or an article riding above the field: what it is, with its ✕. */
@Composable
private fun SnippetCard(title: String, caption: String, onRemove: (() -> Unit)?, loading: Boolean = onRemove == null, onOpen: (() -> Unit)? = null, background: Color = LocalMauriceTheme.current.surface) {
    val theme = LocalMauriceTheme.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(background)
            .clickable(enabled = onOpen != null) { onOpen?.invoke() }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(caption, fontSize = 11.sp, color = theme.inkMute, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (loading) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = theme.inkMute)
        else if (onRemove != null) IconButton(onClick = onRemove, modifier = Modifier.size(24.dp)) { Icon(Icons.Default.Close, null, tint = theme.inkMute, modifier = Modifier.size(14.dp)) }
    }
}

/** An attached photo, with its ✕. */
@Composable
private fun PhotoThumb(jpeg: ByteArray, onRemove: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val bitmap = remember(jpeg) { runCatching { jpeg.decodeToImageBitmap() }.getOrNull() }
    Box(Modifier.size(64.dp)) {
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)))
        } else {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(theme.rule))
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp).clip(CircleShape)
                .background(theme.ink.copy(alpha = 0.7f)).clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Default.Close, null, tint = theme.bg, modifier = Modifier.size(12.dp)) }
    }
}

/** `@maurice` drawn in [colour] in the composer of a room; nothing moves, the offsets are the text's own. */
private class MentionColour(private val colour: Color) : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val ranges = eu.chezmaurice.core.chat.MauriceMention.ranges(text.text)
        if (ranges.isEmpty()) return androidx.compose.ui.text.input.TransformedText(text, androidx.compose.ui.text.input.OffsetMapping.Identity)
        val drawn = androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            for (r in ranges) addStyle(androidx.compose.ui.text.SpanStyle(color = colour), r.first, r.last + 1)
        }
        return androidx.compose.ui.text.input.TransformedText(drawn, androidx.compose.ui.text.input.OffsetMapping.Identity)
    }
    override fun equals(other: Any?) = other is MentionColour && other.colour == colour
    override fun hashCode() = colour.hashCode()
}
