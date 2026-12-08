package eu.chezmaurice.maurice.chat

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import eu.chezmaurice.maurice.sections.LocalSectionShown

/** Only in the section on screen: the one kept alive behind it does not take the gesture. */
@Composable
actual fun BackHandlerCompat(onBack: () -> Unit) = BackHandler(enabled = LocalSectionShown.current, onBack = onBack)
