package eu.chezmaurice.maurice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import eu.chezmaurice.core.consent.AiConsentStore
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.settings.AdminModelsApi
import eu.chezmaurice.core.settings.AdminProvider
import eu.chezmaurice.maurice.consent.ProviderChoiceScreen
import eu.chezmaurice.maurice.consent.ProviderKeyDialog
import eu.chezmaurice.maurice.consent.ownKeyProblem
import eu.chezmaurice.maurice.domains.ProviderStyle
import eu.chezmaurice.maurice.settings.ProviderGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A provider on the admin's own key: its place in the list, its screen, and the words for a refusal. */
class ProviderKeyTest {
    private val hosted = listOf("lyceum", "mistral", "scaleway")
    private val ownKey = listOf("inference-coop")
    /** Nothing listens there: no request of these screens leaves the machine. */
    private val client = ApiClient("http://127.0.0.1:9", "t")

    @Test fun oneAlphabeticalList() {
        assertEquals(listOf("inference-coop", "lyceum", "mistral", "scaleway"), ProviderStyle.listed(hosted, ownKey))
        assertEquals(hosted, ProviderStyle.listed(hosted, emptyList()))
    }

    @Test fun eachRefusalHasItsWords() {
        fun said(status: Int, code: String?) = ownKeyProblem(ApiError(status, "x", code = code))
        assertEquals("providerkey.refused", said(422, "key_refused"))
        assertEquals("providerkey.refused", said(400, "key_missing"))
        assertEquals("providerkey.unchecked", said(502, "key_unchecked"))
        assertEquals("models.provider.error", said(409, "busy"))
        assertEquals("models.provider.error", said(500, null))
        assertEquals("models.provider.error", ownKeyProblem(IllegalStateException()))
    }

    @Test fun theScreens() {
        val shots = mutableListOf<java.io.File>()
        for (frame in listOf(Frames.smallPhone, Frames.phone, Frames.desktop)) for (look in listOf(Looks.day, Looks.night, Looks.english, Looks.bigText)) {
            shots += snapshot("provider-choice-own-key", frame, look) {
                Surface(Modifier.fillMaxSize()) { ProviderChoiceScreen(AiConsentStore(client), null, hosted, owner = true, ownKey = ownKey) }
            }
            shots += snapshot("provider-key", frame, look) {
                Surface(Modifier.fillMaxSize()) { ProviderKeyDialog(AdminModelsApi(client), "inference-coop", onDone = {}) {} }
            }
            shots += snapshot("provider-group-own-key", frame, look) {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(16.dp)) {
                        ProviderGroup(AdminModelsApi(client), AdminProvider("inference-coop", null, true, hosted, ownKey), Color(0xFF2F6F4F)) {}
                    }
                }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }
}
