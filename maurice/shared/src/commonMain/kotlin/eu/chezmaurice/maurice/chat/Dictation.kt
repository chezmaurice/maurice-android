package eu.chezmaurice.maurice.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.chezmaurice.core.dictation.DictationCapability
import eu.chezmaurice.core.store.KeyValueStore
import eu.chezmaurice.maurice.settings.SetSheet
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme

/**
 * The member's way of dictating (`DictationMode` on iOS), chosen at the first
 * tap on the microphone and changed in Settings → Dictation. iOS has a third,
 * on the device only: there is no recogniser on the device here (no Google
 * service), so the household always hears the recording, and the question is
 * asked only of a household that can also write while the member speaks.
 */
enum class DictationMode(val id: String) {
    /** The household's live stream writes while the member speaks, then the same correction at the stop. */
    Live("live"),
    /** At the stop the household hears the whole recording and writes the text. */
    Corrected("corrected");

    companion object {
        /** iOS's key; kept on the device, for whoever uses it. */
        private const val KEY = "maurice.dictationMode"
        fun of(store: KeyValueStore?): DictationMode? = store?.get(KEY)?.let { id -> entries.firstOrNull { it.id == id } }
        fun set(store: KeyValueStore?, mode: DictationMode) { store?.put(KEY, mode.id) }
    }
}

/** Where the whole recording is heard at the stop, as the household's server reports it. */
@Composable
private fun whereCorrected(offer: DictationCapability): String = L(
    when (offer.engine) {
        "local" -> "dictation.choice.where.local"
        "mistral" -> "dictation.choice.where.mistral"
        else -> "dictation.choice.where.scaleway"
    },
)

/** The ways of dictating, each saying where the voice goes, by name. Shared by the question and Settings → Dictation. */
@Composable
fun DictationChoices(offer: DictationCapability, chosen: DictationMode?, onChoose: (DictationMode) -> Unit) {
    val theme = LocalMauriceTheme.current
    val shape = RoundedCornerShape(16.dp)
    for (mode in DictationMode.entries) {
        if (mode == DictationMode.Live && !offer.realtime) continue
        Column(
            Modifier.fillMaxWidth().clip(shape).background(theme.ink.copy(alpha = 0.06f))
                .clickable(role = Role.RadioButton) { onChoose(mode) }.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(L("dictation.choice.${mode.id}.title"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, modifier = Modifier.weight(1f))
                if (mode == chosen) Icon(Icons.Default.Check, null, tint = theme.ink, modifier = Modifier.size(16.dp))
            }
            // "Corrected" on iOS speaks of the device writing as one speaks: here nothing is written before the stop.
            Text(L(if (mode == DictationMode.Live) "dictation.choice.live.body" else "dictation.choice.corrected.body.android"), fontSize = 14.sp, color = theme.inkSoft)
            val place = if (mode == DictationMode.Live) L("dictation.choice.where.live") + " " + whereCorrected(offer) else whereCorrected(offer)
            Text(place, fontSize = 13.sp, fontStyle = FontStyle.Italic, color = theme.inkSoft)
        }
    }
}

/** "How do you want to dictate?" — asked at the first tap on the microphone (`DictationChoiceSheet`). */
@Composable
internal fun DictationChoiceSheet(offer: DictationCapability, chosen: DictationMode?, onDismiss: () -> Unit, onChoose: (DictationMode) -> Unit) {
    val theme = LocalMauriceTheme.current
    SetSheet(onDismiss, alignment = Alignment.Start, spacing = 14.dp) {
        Text(L("dictation.choice.title"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = theme.ink)
        DictationChoices(offer, chosen, onChoose)
        Text(L("dictation.choice.footer"), fontSize = 13.sp, color = theme.inkSoft)
    }
}
