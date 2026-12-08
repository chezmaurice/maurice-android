package eu.chezmaurice.carnet.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import eu.chezmaurice.carnet.LocalCarnetHost

/** The Maurice app, seen from Carnet: is it here, and open one of its conversations. */
interface MauriceApp {
    val installed: Boolean
    fun open(conversationId: String)
}

/**
 * Maurice, from Carnet. When Carnet is a section of the Maurice app (since
 * 7 December 2026) a conversation opens in the app's other section, in
 * place; Carnet alone hands it to the Maurice app installed beside it.
 */
@Composable
fun rememberMauriceApp(): MauriceApp {
    val host = LocalCarnetHost.current ?: return rememberOtherMauriceApp()
    return remember(host) {
        object : MauriceApp {
            override val installed = true
            override fun open(conversationId: String) = host.openConversation(conversationId)
        }
    }
}

/** `maurice://conversations/<id>`, to the Maurice app as another app; none on the desktop, where Maurice is another window. */
@Composable
expect fun rememberOtherMauriceApp(): MauriceApp
