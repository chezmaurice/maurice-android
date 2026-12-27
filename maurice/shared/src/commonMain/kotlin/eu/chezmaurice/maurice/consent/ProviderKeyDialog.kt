package eu.chezmaurice.maurice.consent

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import eu.chezmaurice.core.settings.AdminModelsApi
import eu.chezmaurice.core.settings.AdminProvider
import eu.chezmaurice.core.settings.OwnKeyRefusal
import eu.chezmaurice.maurice.domains.LocalAccent
import eu.chezmaurice.maurice.domains.ProviderSquare
import eu.chezmaurice.maurice.domains.ProviderStyle
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import eu.chezmaurice.ui.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The words for a key that was not taken, as `ProviderKeySheet.swift` picks them. */
internal fun ownKeyProblem(e: Throwable): String = when (OwnKeyRefusal.of(e)) {
    OwnKeyRefusal.Missing, OwnKeyRefusal.Refused -> "providerkey.refused"
    OwnKeyRefusal.Unchecked -> "providerkey.unchecked"
    else -> "models.provider.error"
}

/**
 * The one more screen a provider asks for when the household's host has no
 * key for it (`ProviderKeySheet.swift`): the admin pastes their own, and the
 * household tries it before keeping it. The key goes to the household and
 * nowhere else: it lives in this dialog's memory while it is typed, never in
 * the saved state, the device's store or a log. Opened from the first choice
 * and from Settings → Models, where it also replaces the key in place.
 */
@Composable
fun ProviderKeyDialog(api: AdminModelsApi?, provider: String, onDone: suspend (AdminProvider) -> Unit, onDismiss: () -> Unit) {
    val theme = LocalMauriceTheme.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun save() {
        if (busy || api == null || key.isBlank()) return
        busy = true; problem = null
        scope.launch {
            try {
                val now = api.setOwnKey(provider, key)
                if (now.current != provider) { problem = strings("models.provider.error"); return@launch }
                key = ""
                onDone(now)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                problem = strings(ownKeyProblem(e))
            } finally { busy = false }
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(dismissOnClickOutside = false)) {
        Column(
            Modifier.widthIn(max = 440.dp).clip(RoundedCornerShape(18.dp)).background(theme.bg)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProviderSquare(provider, 34.dp)
                Text(ProviderStyle.plainName(provider), fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = theme.ink)
            }
            Text(L("providerkey.intro"), fontSize = 15.sp, color = theme.inkSoft, lineHeight = 21.sp)
            OutlinedTextField(
                key, { key = it; problem = null }, singleLine = true, enabled = !busy, label = { Text(L("providerkey.field")) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth(),
            )
            problem?.let { Text(it, fontSize = 13.sp, color = Color(0xFFC0392B)) }
            Text(L("providerkey.uses"), fontSize = 12.5.sp, color = theme.inkMute)
            Text(L("providerkey.kept"), fontSize = 12.5.sp, color = theme.inkMute)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onDismiss, enabled = !busy) { Text(L("common.cancel"), color = theme.ink) }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = ::save, enabled = !busy && key.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = LocalAccent.current, contentColor = Color.White),
                ) {
                    if (busy) { CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp); Spacer(Modifier.size(8.dp)) }
                    Text(L(if (busy) "providerkey.checking" else "providerkey.save"))
                }
            }
        }
    }
}
