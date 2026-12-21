package eu.chezmaurice.maurice.onboarding

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.signup.MailEntryPoll
import eu.chezmaurice.core.signup.NameCheck
import eu.chezmaurice.core.signup.SavedEntry
import eu.chezmaurice.core.signup.SignupPoll
import eu.chezmaurice.core.signup.SignupRefusal
import eu.chezmaurice.core.signup.SignupTower
import eu.chezmaurice.maurice.consent.PRIVACY_URL
import eu.chezmaurice.maurice.settings.appLanguage
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TERMS_URL = "https://www.chezmaurice.eu/terms.html"

/**
 * « Créer mon Maurice » (`SignupSheet`): the form, then the same wait as
 * every entry by mail — the click on the mailed link is enough, wherever it
 * is made. Opened from the welcome screen; a sign-up under way (its secret
 * kept on the device) opens straight on the wait.
 */
@Composable
fun SignupDialog(
    session: Session,
    /** The address typed on the welcome screen: the one wished for. */
    name: String = "",
    onJoined: () -> Unit, onDismiss: () -> Unit,
) {
    val tower = rememberTower(session)
    val language = appLanguage(session)
    var poll by remember { mutableStateOf(SignupPoll.saved(session.store)) }
    /** A request the tower handed over while this sign-up waited (a link asked elsewhere, opened here): it goes on in its place. */
    var handed by remember { mutableStateOf<SavedEntry?>(null) }
    EntryDialog(L("signup.title"), L(if (poll == null && handed == null) "common.cancel" else "common.close"), onDismiss) {
        val current = poll
        val other = handed
        if (other != null) androidx.compose.runtime.key(other.poll) {
            MailWait(
                session, tower, other.poll, other.email, other.use,
                onEntered = { MailEntryPoll.save(session.store, null); onJoined() },
                startOver = { MailEntryPoll.save(session.store, null); handed = null },
                initial = "to_create",
                taken = { MailEntryPoll.save(session.store, it); handed = it },
            )
        }
        else if (current != null) MailWait(
            session, tower, current, SignupPoll.email(session.store).orEmpty(), "signup",
            onEntered = { SignupPoll.save(session.store, null); onJoined() },
            startOver = { SignupPoll.save(session.store, null); poll = null },
            taken = { MailEntryPoll.save(session.store, it); handed = it },
        )
        else SignupForm(tower, language, name) { secret, email ->
            SignupPoll.save(session.store, secret)
            SignupPoll.saveEmail(session.store, email)
            poll = secret
        }
    }
}

/**
 * [proved]: an address that already answered a mail, with the request that proves it (poll, address) —
 * shown, not asked, and no confirmation mail follows.
 */
@Composable
internal fun SignupForm(
    tower: SignupTower, language: String, initialName: String, proved: Pair<String, String>? = null,
    onSent: (poll: String, email: String) -> Unit,
) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var firstName by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(initialName) }
    var email by remember { mutableStateOf("") }
    var terms by remember { mutableStateOf(false) }
    /** The address as the tower last judged it: null while unasked. */
    var check by remember { mutableStateOf<NameCheck?>(null) }
    var checking by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val trimmedName = name.trim().lowercase()
    val owner = firstName.trim()
    val canSend = !busy && terms && check?.ok == true && owner.isNotEmpty() && (proved != null || "@" in email)

    // The address, asked about as it is typed.
    LaunchedEffect(trimmedName) {
        check = null
        if (trimmedName.isEmpty()) return@LaunchedEffect
        delay(400)
        checking = true
        try { check = tower.checkName(trimmedName) } catch (e: CancellationException) { throw e } catch (_: Throwable) {} finally { checking = false }
    }
    // Addresses to choose from, from the first name.
    LaunchedEffect(owner) {
        if (owner.length < 2) { suggestions = emptyList(); return@LaunchedEffect }
        delay(900)
        try { suggestions = tower.suggest(owner) } catch (e: CancellationException) { throw e } catch (_: Throwable) {}
    }

    fun send() {
        if (!canSend) return
        error = null; busy = true
        scope.launch {
            try {
                // The `device` is what tells the tower this app enters by mail: no code, no
                // provider, and the terms shown below taken as accepted.
                val address = proved?.second ?: email.trim()
                val wished = check?.name ?: trimmedName
                val secret = if (proved != null) tower.signupProved(proved.first, owner, wished, language, ThisDevice.entry)
                else tower.signup(owner, wished, address, language, ThisDevice.entry)
                onSent(secret, address)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignupRefusal) {
                if (e.code in setOf("taken", "reserved", "shape")) check = NameCheck(ok = false, reason = e.code)
                error = e.said ?: strings("signup.error.generic")
            } catch (_: Throwable) {
                error = strings("signup.error.unreachable")
            } finally { busy = false }
        }
    }

    val caption = Modifier.padding(horizontal = 4.dp)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                firstName, { firstName = it }, singleLine = true, label = { Text(L("signup.first_name")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), modifier = Modifier.fillMaxWidth(),
            )
            Text(L("signup.intro"), fontSize = 12.sp, color = theme.inkMute, modifier = caption)

            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                name, { name = it }, singleLine = true, label = { Text(L("signup.name")) },
                placeholder = { Text(L("signup.name_placeholder")) },
                suffix = { Text(".${tower.zone}", color = theme.inkMute) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (suggestions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (s in suggestions) OutlinedButton(onClick = { name = s }) { Text(s, fontSize = 13.sp, color = theme.ink) }
            }
            val status = check
            when {
                checking -> Text(L("signup.name.checking"), fontSize = 12.sp, color = theme.inkMute, modifier = caption)
                status != null && trimmedName.isNotEmpty() ->
                    if (status.ok) Text("✓  " + L("signup.name.ok", "${status.name ?: trimmedName}.${tower.zone}"), fontSize = 12.sp, color = Color(0xFF2E7D32), modifier = caption)
                    else Text("✕  " + L(when (status.reason) {
                        "taken" -> "signup.name.taken"
                        "reserved" -> "signup.name.reserved"
                        else -> "signup.name.shape"
                    }), fontSize = 12.sp, color = Color(0xFFC0392B), modifier = caption)
                else -> Text(L("signup.name_caption"), fontSize = 12.sp, color = theme.inkMute, modifier = caption)
            }

            Spacer(Modifier.height(10.dp))
            if (proved != null) Text(proved.second, fontSize = 16.sp, color = theme.inkSoft, modifier = caption.padding(vertical = 6.dp))
            else OutlinedTextField(
                email, { email = it }, singleLine = true, label = { Text(L("signup.email")) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(L("signup.email_caption"), fontSize = 12.sp, color = theme.inkMute, modifier = caption)

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(terms, { terms = it }, colors = CheckboxDefaults.colors(checkedColor = theme.ink, checkmarkColor = theme.bg))
                Text(markdownLinks(L("signup.terms", TERMS_URL, PRIVACY_URL), theme.ink), fontSize = 13.sp, color = theme.inkSoft)
            }
            error?.let { Text(it, fontSize = 13.sp, color = Color(0xFFC0392B), modifier = caption) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = ::send, enabled = canSend, modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = theme.ink, contentColor = theme.bg),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = theme.bg, strokeWidth = 2.dp)
                else Text(L("signup.submit"), fontSize = 16.sp)
            }
        }
    }
}

/** `[label](url)` made into links, the rest as written (the terms' line). */
private fun markdownLinks(text: String, ink: Color): AnnotatedString = buildAnnotatedString {
    val link = Regex("""\[([^\]]+)]\(([^)\s]+)\)""")
    var at = 0
    for (m in link.findAll(text)) {
        append(text.substring(at, m.range.first))
        withLink(LinkAnnotation.Url(m.groupValues[2], TextLinkStyles(SpanStyle(color = ink, textDecoration = TextDecoration.Underline)))) {
            append(m.groupValues[1])
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}
