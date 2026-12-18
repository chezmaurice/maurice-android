package eu.chezmaurice.maurice.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import eu.chezmaurice.core.store.KeyValueStore
import eu.chezmaurice.maurice.chat.TurnCostPref
import eu.chezmaurice.ui.L

/** "Show what each reply cost" (SettingsView), a row of the Preferences group. */
@Composable
internal fun TurnCostRow(store: KeyValueStore) {
    val pref = remember(store) { TurnCostPref.of(store) }
    val on by pref.on.collectAsState()
    SetCheckRow(L("settings.turncost.label"), on) { pref.set(!on) }
}
