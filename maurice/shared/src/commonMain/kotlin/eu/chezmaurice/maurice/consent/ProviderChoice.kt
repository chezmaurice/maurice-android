package eu.chezmaurice.maurice.consent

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.chezmaurice.core.consent.AiConsentStore
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.settings.AdminModelsApi
import eu.chezmaurice.maurice.chat.legible
import eu.chezmaurice.maurice.domains.LocalAccent
import eu.chezmaurice.maurice.domains.ProviderSquare
import eu.chezmaurice.maurice.domains.ProviderStyle
import eu.chezmaurice.ui.BoaterHat
import eu.chezmaurice.ui.DomainGlyphs
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.wordmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Where Maurice thinks, chosen before the first conversation
 * (`ProviderChoiceView.swift`; the server's docs/entry-by-mail.md, "Provider
 * before the first conversation"). A hosted household is born without a
 * provider: nothing is chosen for it. Its owner picks one among those
 * [offered], or one of [ownKey], which asks for a key of their own first
 * ([ProviderKeyDialog]) — listed alike, alphabetically, none ahead — and each member then
 * answers the usual question about the one in place. Anyone else is told the
 * owner has not chosen yet.
 */
@Composable
fun ProviderChoiceScreen(store: AiConsentStore, api: AdminModelsApi?, offered: List<String>, owner: Boolean, ownKey: List<String> = emptyList()) {
    val theme = LocalMauriceTheme.current
    val accent = LocalAccent.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var askingKey by remember { mutableStateOf(false) }

    /** Ask the host for the provider, then read until it is in place: a minute or so. The usual question about it comes next by itself. */
    fun choose() {
        val id = picked ?: return
        if (busy || api == null) return
        busy = true; problem = null
        scope.launch {
            try {
                var state = api.setProvider(id)
                var waited = 0
                while (state.pending != null && waited < 90) {
                    delay(2_000)
                    waited++
                    runCatching { api.provider() }.onSuccess { state = it }.onFailure { if (it is CancellationException) throw it }
                }
                if (state.current != id) { problem = strings("models.provider.error"); return@launch }
                store.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiError) {
                problem = strings(when (e.status) { 429 -> "models.provider.too_many"; 503 -> "models.provider.unavailable"; else -> "models.provider.error" })
            } catch (_: Throwable) {
                problem = strings("models.provider.error")
            } finally { busy = false }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) store.postponeProvider(true) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize().background(theme.bg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 32.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BoaterHat(size = 34.dp, color = theme.ink)
                        Text(L("providerchoice.title"), style = wordmark(26.sp), color = theme.ink)
                        Text(L(if (owner) "providerchoice.intro" else "providerchoice.member"), fontSize = 15.sp, color = theme.inkSoft, lineHeight = 21.sp)
                    }
                    if (owner) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (id in ProviderStyle.listed(offered, ownKey)) {
                                val shape = RoundedCornerShape(14.dp)
                                val chosen = picked == id
                                Row(
                                    Modifier.fillMaxWidth().clip(shape).background(theme.surface)
                                        .border(if (chosen) 1.5.dp else 0.5.dp, if (chosen) legible(accent, theme.isDark) else theme.rule, shape)
                                        .selectable(selected = chosen, enabled = !busy, role = Role.RadioButton) { picked = id; problem = null }
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    ProviderSquare(id, 30.dp)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(ProviderStyle.plainName(id), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.ink)
                                        if (strings.has("signup.provider.$id")) Text(L("signup.provider.$id"), fontSize = 12.5.sp, color = theme.inkMute)
                                    }
                                    RadioButton(chosen, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = legible(accent, theme.isDark), unselectedColor = theme.inkMute))
                                }
                            }
                        }
                        Text(L("providerchoice.note"), fontSize = 12.5.sp, color = theme.inkMute)
                    }
                    problem?.let { Text(it, fontSize = 13.sp, color = Color(0xFFC0392B)) }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val wide = Modifier.widthIn(max = 400.dp).fillMaxWidth()
                    val filled = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White)
                    if (owner) Button(onClick = { if (picked in ownKey) askingKey = true else choose() }, enabled = !busy && picked != null, colors = filled, modifier = wide) {
                        if (busy) { CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp); Spacer(Modifier.size(8.dp)) }
                        Text(
                            if (busy) L("providerchoice.pending") else picked?.let { L("providerchoice.choose", ProviderStyle.plainName(it)) } ?: L("providerchoice.choose_none"),
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else Button(onClick = { busy = true; scope.launch { try { store.refresh() } finally { busy = false } } }, enabled = !busy, colors = filled, modifier = wide) {
                        Text(L("providerchoice.again"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    // Looking around first is allowed: the composer says what is missing.
                    OutlinedButton(onClick = { store.postponeProvider(true) }, enabled = !busy, modifier = wide) {
                        Text(L("providerchoice.later"), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.ink, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
        }
    }
    val keyFor = picked
    if (askingKey && keyFor != null) ProviderKeyDialog(api, keyFor, onDone = { store.refresh() }) { askingKey = false }
}

/** Over the composer while no provider is chosen and the question was put off. */
@Composable
fun ProviderToChooseBanner(owner: Boolean, onChoose: () -> Unit, modifier: Modifier = Modifier) {
    val theme = LocalMauriceTheme.current
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.fillMaxWidth().clip(shape).background(theme.surface).border(0.5.dp, theme.rule, shape).padding(12.dp)) {
        Icon(DomainGlyphs.of("sparkles"), null, tint = theme.inkSoft, modifier = Modifier.size(15.dp))
        Spacer(Modifier.size(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(L(if (owner) "providerchoice.banner" else "providerchoice.banner_member"), fontSize = 13.sp, color = theme.ink)
            Text(
                L("providerchoice.banner_open"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = legible(LocalAccent.current, theme.isDark),
                modifier = Modifier.clickable(role = Role.Button, onClick = onChoose),
            )
        }
    }
}
