package eu.chezmaurice.maurice.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.settings.AdminModels
import eu.chezmaurice.core.settings.AdminModelsApi
import eu.chezmaurice.maurice.chat.legible
import eu.chezmaurice.maurice.domains.LocalAccent
import eu.chezmaurice.maurice.domains.LocalDomains
import eu.chezmaurice.maurice.domains.ProviderStyle
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Settings → Models, the admin's (`ModelsPane.swift`): everyone's model, and
 * the ones offered beside it — to the whole household, or to some members
 * only. With nothing offered, nobody is shown a choice of model anywhere in
 * the app.
 */
@Composable
internal fun ModelsPane(session: Session) {
    val theme = LocalMauriceTheme.current
    val accent = legible(LocalAccent.current, theme.isDark)
    val api = remember { session.api()?.let(::AdminModelsApi) } ?: return
    val domains = LocalDomains.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<AdminModels?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    /** One change at a time; the member's own list of models follows what the admin just did. */
    fun change(block: suspend () -> AdminModels) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                data = block()
                failed = false
                // The chat's model pill and the domain editor read the member's own list.
                domains?.refreshModels()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                failed = true
            }
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        try { data = api.load(); failed = false }
        catch (e: CancellationException) { throw e }
        catch (_: Throwable) { failed = true }
    }

    val models = data
    if (models == null) {
        if (failed) SetCaption(L("models.error"))
        else CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = theme.inkMute)
        return
    }

    // Everyone's model
    SetGroup(L("models.default.kicker")) {
        val current = models.current
        val recommended = models.recommended
        SetCard {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                ProviderSquare(current?.provider ?: "scaleway")
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(current?.name ?: models.defaultModel, fontSize = 13.5.sp, color = theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    current?.sub?.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 11.5.sp, color = theme.inkMute, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                if (models.models.size > 1) Box {
                    var open by remember { mutableStateOf(false) }
                    Text(
                        L("models.default.change"), fontSize = 12.5.sp, color = accent,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !busy) { open = true }.padding(4.dp),
                    )
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        for (m in models.models) DropdownMenuItem(
                            text = { Text(m.name) },
                            trailingIcon = if (m.isDefault) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                            onClick = { open = false; if (!m.isDefault) change { api.setDefault(m.id) } },
                        )
                    }
                }
            }
        }
        when {
            recommended != null && recommended.id == models.defaultModel -> SetCaption(L("models.default.recommended"))
            recommended != null -> {
                SetCaption(L("models.default.caption"))
                Text(
                    L("models.default.use_recommended", recommended.name), fontSize = 12.5.sp, color = accent,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !busy) { change { api.setDefault(recommended.id) } },
                )
            }
            else -> SetCaption(L("models.default.caption"))
        }
    }

    // Also offered
    val others = models.others
    if (others.isNotEmpty()) SetGroup(L("models.offered.kicker")) {
        SetCard {
            others.forEachIndexed { index, m ->
                if (index > 0) SetDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProviderSquare(m.provider)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(m.name, fontSize = 13.5.sp, color = theme.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        m.desc?.takeIf { it.isNotEmpty() }?.let { Text(it, fontSize = 11.5.sp, color = theme.inkMute, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    Spacer(Modifier.width(8.dp))
                    ForWhom(m, models.members, enabled = !busy,
                        onOffer = { on -> change { api.offer(models.offeredWith(m.id, on)) } },
                        onGrant = { member, on -> change { api.grant(m.id, (m.grantedTo.toSet().let { if (on) it + member else it - member }).toList()) } })
                }
            }
        }
        SetCaption(L("models.offered.caption"))
    }
    if (failed) StatusLine(L("models.error"), bad = true)
}

/** Who may choose this model: the whole household, some members, or nobody. */
@Composable
private fun ForWhom(m: AdminModels.Row, members: List<AdminModels.Member>, enabled: Boolean, onOffer: (Boolean) -> Unit, onGrant: (String, Boolean) -> Unit) {
    val theme = LocalMauriceTheme.current
    val accent = legible(LocalAccent.current, theme.isDark)
    val names = members.filter { it.id in m.grantedTo }.map { it.displayName }
    val summary = when {
        m.offered -> L("models.for.everyone")
        names.isEmpty() -> L("models.for.nobody")
        else -> names.joinToString(", ")
    }
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled) { open = true }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                summary, fontSize = 12.5.sp, color = if (m.offered || names.isNotEmpty()) accent else theme.inkMute,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 130.dp),
            )
            Icon(Icons.Default.KeyboardArrowDown, null, tint = theme.inkMute, modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(L("models.for.everyone")) },
                trailingIcon = if (m.offered) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                onClick = { open = false; onOffer(!m.offered) },
            )
            if (!m.offered && members.isNotEmpty()) {
                HorizontalDivider(color = theme.rule)
                Text(L("models.for.only"), fontSize = 11.sp, color = theme.inkMute, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                for (member in members) {
                    val on = member.id in m.grantedTo
                    DropdownMenuItem(
                        text = { Text(member.displayName) },
                        trailingIcon = if (on) ({ Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }) else null,
                        onClick = { open = false; onGrant(member.id, !on) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderSquare(provider: String) =
    Box(Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(ProviderStyle.fill(provider)))
