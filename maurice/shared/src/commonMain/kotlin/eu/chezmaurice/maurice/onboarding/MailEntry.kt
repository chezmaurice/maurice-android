package eu.chezmaurice.maurice.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.session.MauriceInvitation
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.signup.EntryDevice
import eu.chezmaurice.core.signup.EntryHousehold
import eu.chezmaurice.core.signup.EntryProblem
import eu.chezmaurice.core.signup.EntryState
import eu.chezmaurice.core.signup.LinkOutcome
import eu.chezmaurice.core.signup.MailEntryFlow
import eu.chezmaurice.core.signup.MailEntryPoll
import eu.chezmaurice.core.signup.SavedEntry
import eu.chezmaurice.core.signup.SignupPoll
import eu.chezmaurice.core.signup.SignupRefusal
import eu.chezmaurice.core.signup.SignupTower
import eu.chezmaurice.core.signup.entryLinkPage
import eu.chezmaurice.core.signup.entryLinkToken
import eu.chezmaurice.core.signup.entryUnderWay
import eu.chezmaurice.core.signup.openEntryLink
import eu.chezmaurice.maurice.settings.appLanguage
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.Strings
import eu.chezmaurice.ui.wordmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/*
 * Entering a Maurice by mail (`MailEntryViews.swift`, 7f1687c..93375fb; the
 * server's docs/entry-by-mail.md). The address, then one wait that serves a
 * sign-up, an entry, a forgotten PIN and an invitation alike: the tower is
 * asked what became of the link, and the household what it wants next.
 */

private val Problem = Color(0xFFC0392B)

/** What this app runs on, as the tower shows it on the page "this device is waiting". Each launcher says. */
object ThisDevice {
    var entry: EntryDevice = EntryDevice("desktop", "Desktop")

    /**
     * Opens a page in the browser. Android's launcher sets it: the links of
     * Maurice's mails open this app there, so the page behind one must be
     * handed to a browser by name, never back to the app.
     */
    var browser: ((String) -> Unit)? = null
}

/** The links of Maurice's mails the app was opened with, until a screen takes them. */
object MailLinks {
    /** The token of `https://account.<tower>/e/<token>`: taken by the wait that asked for it, else by the root. */
    val pending = MutableStateFlow<String?>(null)
    /** An invitation's link, which only the root takes. */
    internal val invite = MutableStateFlow<String?>(null)
    /** The waits on screen, which take a link before the root does. */
    internal var waits = 0

    /** True when [url] was a mailed link, now waiting. */
    fun open(url: String): Boolean = entryLinkToken(url)?.also { pending.value = it } != null

    /**
     * At the root of the app: the link of a mail when no wait is there to take
     * it — the app was quit meanwhile, or the link is an invitation
     * (`MailLinks`). Placed once, inside the strings and the theme.
     */
    @Composable
    fun Handle(session: Session) {
        val strings = LocalStrings.current
        val uri = LocalUriHandler.current
        val tower = rememberTower(session)
        var waiting by remember { mutableStateOf<SavedEntry?>(null) }
        /** The poll of a request the tower handed over: its wait opens on the form. */
        var handed by remember { mutableStateOf<String?>(null) }
        var problem by remember { mutableStateOf<String?>(null) }

        // No Maurice knows the address: the request the link belongs to is this install's from here on.
        fun adopt(entry: SavedEntry) {
            MailEntryPoll.save(session.store, entry)
            handed = entry.poll
            waiting = entry
        }
        suspend fun take(token: String) {
            when (val outcome = openEntryLink(tower, token, entryUnderWay(session.store), ThisDevice.entry)) {
                is LinkOutcome.Wait -> if (outcome.taken) adopt(outcome.entry) else waiting = outcome.entry
                is LinkOutcome.Browser -> openInBrowser(outcome.url, uri::openUri)
                is LinkOutcome.Failed -> problem = strings.said(outcome.problem)
                LinkOutcome.Nothing -> {}
            }
        }
        LaunchedEffect(tower) {
            pending.collect { token ->
                if (token == null) return@collect
                // A wait on screen takes it first.
                delay(400)
                if (waits > 0 || pending.value != token) return@collect
                pending.value = null
                take(token)
            }
        }
        // An invitation met by a wait that was for something else.
        LaunchedEffect(tower) {
            invite.collect { token -> if (token != null) { invite.value = null; take(token) } }
        }

        waiting?.let { w ->
            fun clear() {
                if (w.use == "signup") SignupPoll.save(session.store, null) else if (w.use != "invite") MailEntryPoll.save(session.store, null)
                waiting = null
            }
            EntryDialog(L(if (w.use == "invite") "mailentry.invite_title" else "mailentry.title"), L("common.close"), onDismiss = { waiting = null }) {
                androidx.compose.runtime.key(w.poll) {
                    MailWait(session, tower, w.poll, w.email, w.use, onEntered = ::clear, startOver = ::clear,
                        initial = if (w.poll == handed) "to_create" else "sent", taken = ::adopt)
                }
            }
        }
        problem?.let {
            AlertDialog(onDismissRequest = { problem = null }, text = { Text(it) },
                confirmButton = { TextButton(onClick = { problem = null }) { Text(L("common.close")) } })
        }
    }
}

private fun openInBrowser(url: String, fallback: (String) -> Unit) {
    runCatching { ThisDevice.browser?.invoke(url) ?: fallback(url) }
}

/** The tower, spoken to in the member's language. */
@Composable
internal fun rememberTower(session: Session): SignupTower {
    val language = appLanguage(session)
    val http = remember { ApiClient.defaultHttpClient() }
    return remember(language) { SignupTower(http, language = language) }
}

/** The tower's own sentence when it gave one, else ours. */
internal fun Strings.said(problem: EntryProblem): String = problem.said ?: this(problem.key)

/** A full-screen sheet of the way in: its title, Cancel or Close, what it holds. */
@Composable
internal fun EntryDialog(title: String, dismiss: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val theme = LocalMauriceTheme.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(theme.bg).safeDrawingPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterStart)) { Text(dismiss, color = theme.ink) }
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, modifier = Modifier.align(Alignment.Center))
                }
                content()
            }
        }
    }
}

/**
 * « Entrer avec mon adresse mail » (`MailEntrySheet`): the address, then the
 * wait. [use] is "enter", or "pin" for a forgotten PIN; [preferred] the
 * household asked from, chosen without asking among those that know the address.
 */
@Composable
fun MailEntryDialog(
    session: Session, use: String = "enter", prefill: String = "", preferred: String? = null,
    /** The address was given on the welcome screen ([prefill]): the mail leaves at once. */
    sendAtOnce: Boolean = false,
    onEntered: () -> Unit, onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    val tower = rememberTower(session)
    val language = appLanguage(session)
    var email by remember { mutableStateOf(prefill) }
    // One under way: straight to the wait — for the address just given, when one was.
    var waiting by remember { mutableStateOf(MailEntryPoll.saved(session.store)?.takeIf { it.use == use && (!sendAtOnce || it.email == prefill) }) }
    /** The poll of a request the tower handed over: its wait opens on the form. */
    var handed by remember { mutableStateOf<String?>(null) }
    /** The review instance's address was given: its word is asked, no mail leaves. */
    var review by remember { mutableStateOf<Pair<String, String>?>(null) }
    var word by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // The PIN was asked and is forgotten: the same address is mailed a link
    // for a new one, without leaving the sheet (iOS 8d3121c).
    var forgot by remember { mutableStateOf(false) }
    val asked = if (forgot) "pin" else use

    fun send(raw: String, use: String = asked) {
        val address = raw.trim()
        if ("@" !in address || busy) return
        busy = true; error = null
        scope.launch {
            try {
                val answer = tower.enter(address, language, ThisDevice.entry, use)
                val instance = answer.review
                if (instance != null) { review = (MauriceInvitation.address(instance.server) ?: instance.server) to address; return@launch }
                val entry = SavedEntry(answer.poll, address, use)
                MailEntryPoll.save(session.store, entry)
                waiting = entry
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignupRefusal) {
                error = if (e.status == 429) strings("mailentry.error.limited") else e.said ?: strings("signup.error.generic")
            } catch (_: Throwable) {
                error = strings("signup.error.unreachable")
            } finally { busy = false }
        }
    }

    LaunchedEffect(Unit) { if (sendAtOnce && waiting == null) send(prefill) }

    // The people who test the app for a store cannot read a mailbox of ours:
    // on the review instance alone, a word stands in for the mail.
    fun enterReview(server: String, address: String) {
        if (busy || word.isEmpty()) return
        busy = true; error = null
        scope.launch {
            try {
                session.enterReview(server, address, word)
                onEntered()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                error = strings(if (e.status == 429) "mailentry.error.limited" else if (e.status == 0) "signup.error.unreachable" else "mailentry.review_wrong")
            } catch (_: Throwable) {
                error = strings("signup.error.unreachable")
            } finally { busy = false }
        }
    }

    EntryDialog(L(if (asked == "pin") "mailentry.pin_title" else "mailentry.title"), L(if (waiting == null) "common.cancel" else "common.close"), onDismiss) {
        val instance = review
        val current = waiting
        when {
            instance != null -> EntryForm(
                caption = L("mailentry.review_intro"), error = error, action = L("mailentry.enter"), busy = busy,
                enabled = word.isNotEmpty(), onAction = { enterReview(instance.first, instance.second) }, header = instance.second,
            ) {
                OutlinedTextField(
                    word, { word = it }, singleLine = true, label = { Text(L("mailentry.review_word")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { enterReview(instance.first, instance.second) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // A new request is a new wait.
            current != null -> androidx.compose.runtime.key(current.poll) {
                MailWait(
                    session, tower, current.poll, current.email, asked, preferred,
                    onEntered = { MailEntryPoll.save(session.store, null); onEntered() },
                    startOver = { MailEntryPoll.save(session.store, null); forgot = false; waiting = null },
                    resend = { send(current.email) },
                    forgot = if (asked == "enter") { { forgot = true; send(current.email, "pin") } } else null,
                    initial = if (current.poll == handed) "to_create" else "sent",
                    taken = { entry -> MailEntryPoll.save(session.store, entry); forgot = false; handed = entry.poll; waiting = entry },
                )
            }
            else -> EntryForm(
                caption = L(if (use == "pin") "mailentry.pin_intro" else "mailentry.intro"), error = error, action = L("mailentry.send"),
                busy = busy, enabled = "@" in email, onAction = { send(email) },
            ) {
                OutlinedTextField(
                    email, { email = it }, singleLine = true, label = { Text(L("signup.email")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { send(email) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** One or two fields, what they are for, what went wrong, and the action. */
@Composable
private fun EntryForm(
    caption: String, error: String?, action: String, busy: Boolean, enabled: Boolean, onAction: () -> Unit,
    header: String? = null, footer: (@Composable () -> Unit)? = null, fields: @Composable () -> Unit,
) {
    val theme = LocalMauriceTheme.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            header?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = theme.inkSoft, modifier = Modifier.padding(horizontal = 4.dp)) }
            fields()
            Text(caption, fontSize = 12.sp, color = theme.inkMute, modifier = Modifier.padding(horizontal = 4.dp))
            error?.let { Text(it, fontSize = 13.sp, color = Problem, modifier = Modifier.padding(horizontal = 4.dp)) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onAction, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = theme.ink, contentColor = theme.bg),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = theme.bg, strokeWidth = 2.dp)
                else Text(action, fontSize = 16.sp)
            }
            footer?.let { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { it() } }
        }
    }
}

/**
 * The wait, and what the household asks next (`MailWaitView`). [use]:
 * "signup", "enter", "pin" or "invite". [resend] sends the mail again; null
 * where there is nothing to send again.
 */
@Composable
internal fun MailWait(
    session: Session, tower: SignupTower, poll: String, email: String, use: String, preferred: String? = null,
    onEntered: () -> Unit, startOver: () -> Unit, resend: (() -> Unit)? = null,
    /** « PIN oublié ? » where the PIN is asked: asks for a new one by mail. */
    forgot: (() -> Unit)? = null,
    /** Where the wait opens: `to_create` for a request the tower just handed over. */
    initial: String = "sent",
    /**
     * The link opened here belonged to another request (the first of two mails, or one asked from
     * another device), for an address no Maurice knows: the tower handed that request over. The
     * link is used up by that very answer, so the caller goes on with the entry given — kept on
     * the device, and waited for in place of this one.
     */
    taken: (SavedEntry) -> Unit,
) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val language = appLanguage(session)
    val flow = remember(poll) {
        MailEntryFlow(tower, session, poll, use, ThisDevice.entry, preferred, onEntered = {
            // Forgotten at once: signing in may take this screen away before it hears of it.
            if (use == "signup") SignupPoll.save(session.store, null) else if (use != "invite") MailEntryPoll.save(session.store, null)
        }, initial = initial)
    }
    val state by flow.state.collectAsState()
    LaunchedEffect(flow) { flow.follow() }
    LaunchedEffect(state.entered) { if (state.entered) onEntered() }
    DisposableEffect(Unit) { MailLinks.waits++; onDispose { MailLinks.waits-- } }
    // The link of the mail, opened on this very device: it is this request's
    // when the tower says so, and the wait goes on by itself.
    LaunchedEffect(flow) {
        MailLinks.pending.collect { token ->
            if (token == null) return@collect
            MailLinks.pending.value = null
            try {
                val opened = tower.openLink(token, poll)
                val create = opened.create
                if (opened.page != null) openInBrowser(opened.page!!, uri::openUri)
                else if (create != null) taken(SavedEntry(create.poll, create.email, "enter"))
                else if (opened.invite) MailLinks.invite.value = token
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignupRefusal) {
                // Not a link of the entry by mail: the browser's to show.
                if (e.status == 404) openInBrowser(entryLinkPage(token, tower.base), uri::openUri)
            } catch (_: Throwable) {
            }
        }
    }

    val chosen = state.chosen
    val question = state.question
    when {
        chosen != null && question != null -> PinQuestion(chosen, question, use, state, forgot) { pin, confirm -> scope.launch { flow.answer(pin, confirm) } }
        state.choosing -> Chooser(state.households) { scope.launch { flow.choose(it) } }
        // The address answered and no Maurice knows it: make one. The same request goes on,
        // so the wait takes over once the form is sent.
        state.state == "to_create" -> SignupForm(tower, language, "", proved = poll to email) { _, _ -> flow.signedUp() }
        else -> WaitStatus(state, email, use, startOver, resend)
    }
}

/** The mail, the making, or why it stopped. */
@Composable
private fun WaitStatus(state: EntryState, email: String, use: String, startOver: () -> Unit, resend: (() -> Unit)?) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    var sentAgain by remember { mutableStateOf(false) }
    val icon = when (state.state) {
        "undeliverable", "lost" -> "exclamationmark.triangle.fill"
        "refused" -> "hand.raised"
        "expired" -> "clock"
        "building" -> "sparkles"
        "approved" -> "checkmark.circle"
        else -> "envelope"
    }
    val headline = when (state.state) {
        "undeliverable" -> L("mailentry.undeliverable", email)
        "refused" -> L("mailentry.refused")
        "expired" -> L("mailentry.expired")
        "lost" -> L("signup.wait.lost")
        "building" -> L("signup.wait.making")
        "approved" -> L(if (state.unanswered) "signup.wait.address" else "mailentry.entering")
        else -> L("mailentry.look", email)
    }
    val detail = when (state.state) {
        "undeliverable" -> L("mailentry.undeliverable_detail")
        "refused" -> L("mailentry.refused_detail")
        "expired" -> L("mailentry.expired_detail")
        "lost" -> null
        "building" -> L("signup.wait.making_detail")
        "approved" -> if (state.unanswered) L("signup.wait.address_detail") else null
        else -> L(if (use == "signup") "mailentry.look_detail_signup" else "mailentry.look_detail")
    }
    Column(
        Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
    ) {
        Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Icon(DomainGlyphs.of(icon), null, tint = theme.inkMute, modifier = Modifier.size(46.dp))
            Text(headline, style = wordmark(21.sp), color = theme.ink, textAlign = TextAlign.Center)
            detail?.let { Text(it, fontSize = 15.sp, color = theme.inkMute, textAlign = TextAlign.Center) }
            state.problem?.let { Text(strings.said(it), fontSize = 13.sp, color = Problem, textAlign = TextAlign.Center) }
            if (!state.stopped) CircularProgressIndicator(Modifier.size(20.dp), color = theme.inkMute, strokeWidth = 2.dp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (state.state == "sent" && resend != null) TextButton(onClick = { sentAgain = true; resend() }, enabled = !sentAgain) {
                Text(L(if (sentAgain) "mailentry.sent_again" else "mailentry.resend"), fontSize = 13.sp, color = if (sentAgain) theme.inkMute else theme.ink)
            }
            TextButton(onClick = startOver) {
                Text(
                    L(if (use == "signup") "signup.start_over" else "mailentry.change_address"), fontSize = 13.sp,
                    color = if (state.stopped || use != "signup") theme.ink else Problem,
                )
            }
        }
    }
}

/** The address is known to several Maurices: which one. */
@Composable
private fun Chooser(households: List<EntryHousehold>, onChoose: (EntryHousehold) -> Unit) {
    val theme = LocalMauriceTheme.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(L("mailentry.which"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = theme.inkSoft, modifier = Modifier.padding(horizontal = 4.dp))
            Column(Modifier.fillMaxWidth().clip(shape).background(theme.surface).border(0.5.dp, theme.rule, shape)) {
                for ((index, h) in households.withIndex()) {
                    if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = theme.rule)
                    Column(
                        Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { onChoose(h) }.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(h.title, fontSize = 16.sp, color = theme.ink)
                        Text(h.host, fontSize = 12.sp, color = theme.inkMute)
                    }
                }
            }
        }
    }
}

/** The PIN: asked when the member has one, chosen when they have none. */
@Composable
private fun PinQuestion(household: EntryHousehold, question: String, use: String, state: EntryState, forgot: (() -> Unit)?, onAnswer: (String, String) -> Unit) {
    val strings = LocalStrings.current
    var pin by remember(question) { mutableStateOf("") }
    var confirm by remember(question) { mutableStateOf("") }
    val choosing = question == "pin_to_choose"
    // A PIN refused is cleared for the next try.
    LaunchedEffect(state.problem) { if (state.problem?.key == "mailentry.pin_wrong") pin = "" }
    val ready = pin.length >= 4 && (!choosing || confirm.isNotEmpty())
    val submit = { if (ready && !state.busy) onAnswer(pin, confirm) }
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = if (choosing) ImeAction.Next else ImeAction.Done)
    EntryForm(
        caption = L(if (!choosing) "mailentry.pin_ask" else if (use == "pin") "mailentry.pin_new" else "mailentry.pin_choose"),
        error = state.problem?.let(strings::said), action = L("mailentry.enter"), busy = state.busy, enabled = ready, onAction = submit,
        header = household.title,
        footer = if (question == "pin_required" && forgot != null) { { TextButton(onClick = forgot) { Text(L("mailentry.pin_forgot"), fontSize = 13.sp, color = LocalMauriceTheme.current.inkSoft) } } } else null,
    ) {
        OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit).take(6) }, singleLine = true, label = { Text(L("pinsetup.placeholder")) },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = keyboard,
            keyboardActions = KeyboardActions(onDone = { submit() }), modifier = Modifier.fillMaxWidth(),
        )
        if (choosing) OutlinedTextField(
            confirm, { confirm = it.filter(Char::isDigit).take(6) }, singleLine = true, label = { Text(L("pinsetup.confirm")) },
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = keyboard.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }), modifier = Modifier.fillMaxWidth(),
        )
    }
}
