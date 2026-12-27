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
import eu.chezmaurice.core.settings.AdminProvider
import eu.chezmaurice.maurice.domains.ProviderSquare
import kotlinx.coroutines.delay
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

    // The household's provider, when it has a host to ask for another. A server that does not know
    // the route yet shows no group. Read on its own: the group does not wait for the models.
    var provider by remember { mutableStateOf<AdminProvider?>(null) }
    LaunchedEffect(Unit) {
        try { provider = api.provider() } catch (e: CancellationException) { throw e } catch (_: Throwable) {}
    }
    provider?.takeIf { it.canChange }?.let { first ->
        ProviderGroup(api, first, accent) {
            // The models changed with the provider: the pane reads them again, and so does the member's own list.
            try { data = api.load(); failed = false } catch (e: CancellationException) { throw e } catch (_: Throwable) { failed = true }
            domains?.refreshModels()
        }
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

/**
 * Settings → Models, first group, on a hosted household only: the company
 * whose AI answers this household, and those it may move to (`ProviderGroup`).
 * The keys are the host's, so the household asks and the host does it within
 * a minute or so; the provider is read until it is done. One kind takes the
 * admin's own key instead ([ProviderKeyDialog]): the household tries it and
 * moves at once. All are listed alphabetically and nothing is said for or
 * against any of them.
 */
@Composable
internal fun ProviderGroup(api: AdminModelsApi, first: AdminProvider, accent: androidx.compose.ui.graphics.Color, changed: suspend () -> Unit) {
    val theme = LocalMauriceTheme.current
    val strings = eu.chezmaurice.ui.LocalStrings.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf(first) }
    var asking by remember { mutableStateOf<String?>(null) }
    var askingKey by remember { mutableStateOf<String?>(null) }
    val consent = eu.chezmaurice.maurice.consent.LocalAiConsent.current
    var problem by remember { mutableStateOf<String?>(null) }

    /** The models changed, and with them who each member is asked to agree to. */
    suspend fun moved() { changed(); consent?.refresh() }

    // Read the provider every two seconds until the host is done, then say whether the household moved.
    // A change that was under way when the pane opened is followed too.
    val wanted = data.pending
    LaunchedEffect(wanted) {
        if (wanted == null) return@LaunchedEffect
        while (data.pending != null) {
            delay(2_000)
            try { data = api.provider() } catch (e: CancellationException) { throw e } catch (_: Throwable) {}
        }
        if (data.current == wanted) moved() else problem = strings("models.provider.error")
    }

    SetGroup(L("models.provider.kicker")) {
        SetCard {
            for ((index, id) in ProviderStyle.listed(data.providers, data.ownKeyProviders).withIndex()) {
                if (index > 0) SetDivider()
                val ownKey = id in data.ownKeyProviders
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = data.pending == null) {
                            problem = null
                            // On the one in place, the same screen replaces the key.
                            if (ownKey) askingKey = id else if (id != data.current) asking = id
                        }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProviderSquare(id)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(ProviderStyle.plainName(id), fontSize = 13.5.sp, color = theme.ink)
                        Text(L(if (ownKey && data.current == id) "models.provider.key_saved" else "signup.provider.$id"), fontSize = 11.5.sp, color = theme.inkMute)
                    }
                    if (data.pending == id) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = theme.inkMute)
                    else if (data.current == id) Icon(Icons.Default.Check, null, tint = accent, modifier = Modifier.size(16.dp))
                }
            }
        }
        val said = problem
        when {
            data.pending != null -> SetCaption(L("models.provider.pending"))
            said != null -> Text(said, fontSize = 13.sp, color = androidx.compose.ui.graphics.Color(0xFFC0392B))
            else -> SetCaption(L("models.provider.caption"))
        }
    }

    askingKey?.let { id ->
        eu.chezmaurice.maurice.consent.ProviderKeyDialog(api, id, onDone = { data = it; moved() }) { askingKey = null }
    }

    asking?.let { id ->
        val name = ProviderStyle.plainName(id)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            containerColor = theme.surface,
            title = { Text(L("models.provider.switch_title", name), color = theme.ink) },
            text = { Text(L("models.provider.switch_message", name) + if (data.current in data.ownKeyProviders) " " + L("models.provider.key_forgotten") else "", color = theme.inkSoft) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    asking = null
                    scope.launch {
                        try {
                            data = api.setProvider(id)
                            // Done at once, as when coming back to the provider the host still has: nothing to wait for.
                            if (data.pending == null) { if (data.current == id) moved() else problem = strings("models.provider.error") }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: eu.chezmaurice.core.net.ApiError) {
                            problem = strings(when (e.status) { 429 -> "models.provider.too_many"; 503 -> "models.provider.unavailable"; else -> "models.provider.error" })
                        } catch (_: Throwable) {
                            problem = strings("models.provider.error")
                        }
                    }
                }) { Text(L("models.provider.switch_confirm", name), color = accent) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { asking = null }) { Text(L("common.cancel"), color = theme.ink) } },
        )
    }
}
