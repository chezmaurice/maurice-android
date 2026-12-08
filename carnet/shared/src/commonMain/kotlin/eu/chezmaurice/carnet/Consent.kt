package eu.chezmaurice.carnet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.chezmaurice.core.consent.AiConsentStore
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.maurice.consent.AiConsentScreen
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalStrings
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.launch

/**
 * The question about the AI providers, as Carnet asks it (Carnet iOS
 * `AIConsentStore`, `AIConsentView`): the member's answer is read when they
 * arrive and each time the app comes back — it may have been given in the
 * Maurice app, or a provider added — and the Maurice app's screen comes up,
 * with no way round it, while an answer is owed. A request the server refuses
 * for want of that answer reads it again, and is said as a sentence of
 * Carnet's instead of the server's body.
 */
@Composable
fun CarnetConsent(session: Session, consent: AiConsentStore, ask: Boolean = true) {
    val scope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val refusals = androidx.compose.runtime.remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    DisposableEffect(session, strings) {
        session.consentRefused = { refusals.tryEmit(Unit); strings("ai.consent.carnet.refused") }
        onDispose { session.consentRefused = null }
    }
    LaunchedEffect(consent) {
        consent.refresh()
        refusals.collect { consent.refresh() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(consent, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_START) scope.launch { consent.refresh() } }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val state by consent.state.collectAsState()
    // In the Maurice app the question is the app's own screen: not asked twice.
    if (ask && state.needsAnswer) CarnetConsentScreen(consent)
}

/** The Maurice app's screen in Carnet's words; [onClose] when the member opened it from their sheet. */
@Composable
fun CarnetConsentScreen(consent: AiConsentStore, onClose: (() -> Unit)? = null) {
    val state by consent.state.collectAsState()
    AiConsentScreen(
        consent, state.providers, state.newProviders, renewing = state.accepted,
        footer = L("ai.consent.carnet.footer", L("privacy.section"), L("ai.consent.carnet.row")),
        failed = L("ai.consent.carnet.failed"),
        currentAnswer = if (onClose != null) state.record?.let { L(if (it.status == "accepted") "ai.consent.carnet.current.accepted" else "ai.consent.carnet.current.declined") } else null,
        onClose = onClose,
    )
}
