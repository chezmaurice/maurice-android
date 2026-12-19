package eu.chezmaurice.maurice.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.model.Member
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.session.PinRules
import eu.chezmaurice.core.settings.SettingsApi
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.Strings
import eu.chezmaurice.ui.wordmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * Members invited by mail (`MailMembersViews.swift`; the server's
 * docs/entry-by-mail.md, "Members"). The owner gives a first name and an
 * address; the household has the tower mail the invitation. Before the first
 * one the owner chooses their own PIN, since a PIN is what stands between the
 * members of a household.
 */

private val Problem = Color(0xFFC0392B)

/** What a refused invitation says to the owner. */
internal fun Strings.invitationRefusal(e: Throwable): String = when ((e as? ApiError)?.code) {
    "email_invalid" -> this("invitemail.error.invalid")
    "email_taken" -> this("invitemail.error.taken")
    "email_theirs" -> this("invitemail.error.theirs")
    "invitations_limited" -> this("invitemail.error.limited")
    "tower_unreachable" -> this("invitemail.error.unreachable")
    "pin_weak" -> this("pinsetup.weak")
    "pin_format" -> this("pinsetup.invalid")
    else -> this(if (e is ApiError && e.status != 0) "signup.error.generic" else "signup.error.unreachable")
}

/** What became of a member's invitation, in a few words; null once they are in. */
internal fun invitationLabelKey(state: String?): String? = when (state) {
    "sent" -> "invitemail.state.sent"
    "undeliverable" -> "invitemail.state.undeliverable"
    "expired" -> "invitemail.state.expired"
    else -> null
}

private enum class InviteStep { Form, Pin, Sent }

/** « Inviter quelqu'un » : a first name, an address — and, the first time, the owner's own PIN. */
@Composable
internal fun InviteByMailSheet(api: SettingsApi, language: String, onInvited: (Member) -> Unit, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(InviteStep.Form) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val trimmedName = name.trim()
    val address = email.trim()

    suspend fun invite() {
        try {
            onInvited(api.inviteByMail(trimmedName, address, language))
            step = InviteStep.Sent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if ((e as? ApiError)?.code == "owner_pin_first") step = InviteStep.Pin else error = strings.invitationRefusal(e)
        }
    }
    fun send() {
        if (busy || trimmedName.isEmpty() || "@" !in address) return
        busy = true; error = null
        scope.launch { try { invite() } finally { busy = false } }
    }
    fun choosePin() {
        val p = pin.trim()
        val refused = when {
            p.length !in 4..6 || !p.all { it.isDigit() } -> "pinsetup.invalid"
            p != confirm.trim() -> "pinsetup.mismatch"
            PinRules.tooEasy(p) -> "pinsetup.weak"
            else -> null
        }
        if (refused != null) { error = strings(refused); return }
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                api.setOwnPin(p)
                step = InviteStep.Form
                invite()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = strings.invitationRefusal(e)
            } finally { busy = false }
        }
    }

    SetSheet(onDismiss) {
        Text(L(if (step == InviteStep.Pin) "invitemail.pin_title" else "members.invite_someone"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.ink)
        val narrow = Modifier.widthIn(max = 320.dp).fillMaxWidth()
        when (step) {
            InviteStep.Form -> {
                Column(narrow, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(name, L("member.name"), keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next)) { name = it }
                    Field(email, L("invitemail.email"), email = true, onDone = ::send) { email = it }
                    SetCaption(L("invitemail.intro"))
                }
                error?.let { Text(it, fontSize = 13.sp, color = Problem, textAlign = TextAlign.Center) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SetButton(L("common.cancel"), onClick = onDismiss)
                    SetButton(L("invitemail.send"), prominent = true, busy = busy, enabled = trimmedName.isNotEmpty() && "@" in address, onClick = ::send)
                }
            }
            InviteStep.Pin -> {
                val digits = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next)
                Column(narrow, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(pin, L("pinsetup.placeholder"), secret = true, keyboard = digits) { pin = it.filter(Char::isDigit).take(6) }
                    Field(confirm, L("pinsetup.confirm"), secret = true, keyboard = digits.copy(imeAction = ImeAction.Done), onDone = ::choosePin) { confirm = it.filter(Char::isDigit).take(6) }
                    SetCaption(L("invitemail.pin_why", trimmedName))
                }
                error?.let { Text(it, fontSize = 13.sp, color = Problem, textAlign = TextAlign.Center) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SetButton(L("common.cancel"), onClick = onDismiss)
                    SetButton(L("invitemail.pin_then_send"), prominent = true, busy = busy, enabled = pin.isNotEmpty() && confirm.isNotEmpty(), onClick = ::choosePin)
                }
            }
            InviteStep.Sent -> {
                Icon(DomainGlyphs.of("paperplane"), null, tint = theme.inkMute, modifier = Modifier.size(44.dp))
                Text(L("invitemail.sent", trimmedName), style = wordmark(20.sp), color = theme.ink, textAlign = TextAlign.Center)
                Text(L("invitemail.sent_detail", address), fontSize = 14.sp, color = theme.inkMute, textAlign = TextAlign.Center, modifier = narrow)
                SetButton(L("common.close"), prominent = true, onClick = onDismiss)
            }
        }
    }
}

/**
 * On the sheet of a member who has not come in yet: where the invitation
 * went, what became of it, and sending it again — to a corrected address
 * when the first was wrong.
 */
@Composable
internal fun MemberInvitationBlock(api: SettingsApi, member: Member, onChanged: (Member) -> Unit) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var email by remember(member.id) { mutableStateOf(member.email.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val address = email.trim()

    fun resend() {
        if (busy || "@" !in address) return
        busy = true; error = null; note = null
        scope.launch {
            try {
                onChanged(if (!address.equals(member.email.orEmpty(), ignoreCase = true)) api.correctInvitation(member.id, address) else api.resendInvitation(member.id))
                note = strings("invitemail.resent")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = strings.invitationRefusal(e)
            } finally { busy = false }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        invitationLabelKey(member.invitation)?.let {
            Text(L(it), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = if (member.invitation == "sent") theme.inkMute else Problem)
        }
        Field(email, L("invitemail.email"), email = true, modifier = Modifier.widthIn(max = 280.dp).fillMaxWidth(), centered = true, onDone = ::resend) { email = it }
        SetButton(L("invitemail.resend"), symbol = "paperplane", busy = busy, enabled = "@" in address, onClick = ::resend)
        note?.let { Text(it, fontSize = 12.sp, color = theme.inkMute) }
        error?.let { Text(it, fontSize = 12.sp, color = Problem, textAlign = TextAlign.Center) }
    }
}
