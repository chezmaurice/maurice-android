package eu.chezmaurice.maurice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import eu.chezmaurice.core.consent.AiConsentStore
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.signup.MailEntryPoll
import eu.chezmaurice.core.signup.SavedEntry
import eu.chezmaurice.core.signup.towerBaseUrl
import eu.chezmaurice.core.store.MemoryKeyValueStore
import eu.chezmaurice.maurice.consent.ProviderChoiceScreen
import eu.chezmaurice.maurice.consent.ProviderToChooseBanner
import eu.chezmaurice.maurice.onboarding.MailEntryDialog
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The screens of the entry by mail, drawn by the desktop engine in the phone's
 * and the desktop's frames: the address asked, the wait for the mail, the
 * provider to choose. No tower: the wait is drawn as it opens.
 */
class EntryByMailScreenshotTest {
    private val shots = mutableListOf<java.io.File>()
    private val tower = towerBaseUrl

    /** Nothing listens there: no request of these screens leaves the machine. */
    @BeforeTest fun noTower() { towerBaseUrl = "http://127.0.0.1:9" }
    @AfterTest fun theTowerBack() { towerBaseUrl = tower }

    private fun session() = Session(MemoryKeyValueStore(), "maurice")

    @Test fun theAddressIsAsked() {
        for (frame in listOf(Frames.phone, Frames.desktop)) for (look in listOf(Looks.day, Looks.night, Looks.english, Looks.bigText)) {
            for (use in listOf("enter", "pin")) shots += snapshot("mailentry-$use", frame, look) {
                Surface(Modifier.fillMaxSize()) { MailEntryDialog(session(), use = use, prefill = "camille@example.org", onEntered = {}, onDismiss = {}) }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }

    @Test fun theMailIsWaitedFor() {
        for (frame in listOf(Frames.phone, Frames.desktop)) for (look in listOf(Looks.day, Looks.english)) {
            val session = session()
            MailEntryPoll.save(session.store, SavedEntry("p-1", "camille@example.org", "enter"))
            shots += snapshot("mailentry-wait", frame, look) {
                Surface(Modifier.fillMaxSize()) { MailEntryDialog(session, onEntered = {}, onDismiss = {}) }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }

    /** The address answered and no Maurice knows it: the form, the address shown and not asked. */
    @Test fun aMauriceIsMadeFromAnAddressThatAnswered() {
        val tower = eu.chezmaurice.core.signup.SignupTower(ApiClient.defaultHttpClient())
        for (frame in listOf(Frames.phone, Frames.desktop)) for (look in listOf(Looks.day, Looks.night, Looks.english, Looks.bigText)) {
            shots += snapshot("mailentry-create", frame, look) {
                Surface(Modifier.fillMaxSize()) {
                    eu.chezmaurice.maurice.onboarding.SignupForm(tower, "fr", "", proved = "p-1" to "camille@example.org") { _, _ -> }
                }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }

    @Test fun theProviderIsChosen() {
        val offered = listOf("lyceum", "mistral", "scaleway")
        for (frame in listOf(Frames.phone, Frames.desktop)) for (look in listOf(Looks.day, Looks.night, Looks.english)) {
            for (owner in listOf(true, false)) {
                val who = if (owner) "owner" else "member"
                shots += snapshot("provider-$who", frame, look) {
                    Surface(Modifier.fillMaxSize()) { ProviderChoiceScreen(AiConsentStore(ApiClient("http://127.0.0.1:9", "t")), null, offered, owner) }
                }
                shots += snapshot("provider-banner-$who", Frames.smallPhone, look) {
                    Surface(Modifier.fillMaxSize()) { Box(Modifier.padding(12.dp)) { ProviderToChooseBanner(owner, onChoose = {}) } }
                }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }
}
