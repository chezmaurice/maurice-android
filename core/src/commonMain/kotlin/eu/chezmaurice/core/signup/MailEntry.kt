package eu.chezmaurice.core.signup

import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.session.MauriceInvitation
import eu.chezmaurice.core.session.PinRules
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.store.KeyValueStore
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

/*
 * Entering a Maurice by mail (the server's docs/entry-by-mail.md;
 * `MailEntryViews.swift`, 7f1687c..93375fb).
 *
 * One mechanism: a link received by mail. The app asks the tower for one, the
 * person opens it — here or on another device —, the tower hands the app a
 * short attestation that the address answered, and the household it is for
 * decides who comes in: nothing more when its member is alone, a PIN asked or
 * chosen when there are several. The same wait serves a sign-up, an entry, a
 * forgotten PIN and an invitation. An address no Maurice knows leads, by the
 * same link, to making one (`to_create`): the request goes on from the form.
 */

/** What this app runs on, as the tower shows it on the page "this device is waiting": `phone`, `tablet` or `desktop`, and a model. */
@Serializable data class EntryDevice(val kind: String, val label: String)

/** `POST /api/app/enter`: the secret to ask after the request with. */
@Serializable data class EntryPoll(
    val poll: String,
    /** The review instance's own address: its word is asked instead of a mail. */
    val review: Review? = null,
) {
    @Serializable data class Review(val server: String)
}

/** A household that knows the address. */
@Serializable data class EntryHousehold(
    val server: String,
    val name: String? = null,
    @SerialName("display_name") val displayName: String? = null,
) {
    val host: String get() = runCatching { Url(server).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: server
    val title: String get() = displayName?.takeIf { it.isNotEmpty() } ?: host
}

/** `GET /api/app/requests/<poll>`: sent | undeliverable | to_create | building | approved | refused | expired. */
@Serializable data class EntryRequest(val state: String, val households: List<EntryHousehold> = emptyList())

/**
 * `POST /api/app/links/open`: the link is this app's to open ([state]), another device's ([page], for the browser),
 * an invitation, or — the link of a mail to an address no Maurice knows, opened without the request it was asked
 * with — a request handed over to this app ([create]). That answer uses the link up: go on with its poll.
 */
@Serializable data class LinkOpened(val state: String? = null, val page: String? = null, val invite: Boolean = false, val create: Create? = null) {
    @Serializable data class Create(val poll: String, val email: String)
}

/** The token of `https://account.<tower>/e/<token>`, when the URL is one. */
fun entryLinkToken(url: String, towerUrl: String = towerBaseUrl): String? {
    val link = runCatching { Url(url.trim()) }.getOrNull() ?: return null
    val tower = runCatching { Url(towerUrl) }.getOrNull() ?: return null
    if (link.host.isEmpty() || !link.host.equals(tower.host, ignoreCase = true)) return null
    val parts = link.encodedPath.split('/').filter { it.isNotEmpty() }
    return if (parts.size == 2 && parts[0] == "e") parts[1] else null
}

/** The link itself, for the browser. */
fun entryLinkPage(token: String, towerUrl: String = towerBaseUrl): String = towerUrl.trimEnd('/') + "/e/" + token

/** An entry under way: what was asked, of which address, and the secret to ask after it. `use`: signup | enter | pin | invite. */
data class SavedEntry(val poll: String, val email: String, val use: String)

/**
 * An entry under way, kept on the device like a sign-up's: quitting the app
 * to read the mail loses nothing.
 */
object MailEntryPoll {
    private const val KEY = "maurice.entry.poll"
    fun saved(store: KeyValueStore): SavedEntry? {
        val parts = store.getSecret(KEY)?.split('\n', limit = 3) ?: return null
        return if (parts.size == 3 && parts[0].isNotEmpty()) SavedEntry(parts[0], parts[1], parts[2]) else null
    }
    fun save(store: KeyValueStore, entry: SavedEntry?) =
        store.putSecret(KEY, entry?.let { "${it.poll}\n${it.email}\n${it.use}" })
}

/** The request this install asked for, if one is under way: an entry or a new PIN first, else a sign-up. */
fun entryUnderWay(store: KeyValueStore): SavedEntry? =
    MailEntryPoll.saved(store) ?: SignupPoll.saved(store)?.let { SavedEntry(it, SignupPoll.email(store).orEmpty(), "signup") }

/** What is wrong, as a key of the strings table; [said] is the tower's own sentence, shown instead when there is one. */
data class EntryProblem(val key: String, val said: String? = null)

/** What becomes of a mailed link the app was opened with. */
sealed interface LinkOutcome {
    /**
     * It belongs to a request of this app's: wait for it (or, for an invitation, enter with it).
     * [taken]: the tower handed the request over with this answer, towards making a Maurice — the
     * entry is to be kept on the device, and its wait opens on the form.
     */
    data class Wait(val entry: SavedEntry, val taken: Boolean = false) : LinkOutcome
    /** Another device's, or not a link of the entry by mail: the browser's to show. */
    data class Browser(val url: String) : LinkOutcome
    data class Failed(val problem: EntryProblem) : LinkOutcome
    /** Opened, with nothing here to show for it. */
    data object Nothing : LinkOutcome
}

/**
 * A mailed link opened with no wait on screen (`MailLinks.open`): the app was
 * quit meanwhile, or the link is an invitation. [mine] is the request this
 * install asked for, if any.
 */
suspend fun openEntryLink(tower: SignupTower, token: String, mine: SavedEntry?, device: EntryDevice): LinkOutcome = try {
    val opened = tower.openLink(token, mine?.poll)
    when {
        opened.invite -> LinkOutcome.Wait(SavedEntry(tower.exchange(token, device), "", "invite"))
        opened.create != null -> LinkOutcome.Wait(SavedEntry(opened.create.poll, opened.create.email, "enter"), taken = true)
        opened.page != null -> LinkOutcome.Browser(opened.page)
        mine != null -> LinkOutcome.Wait(mine)
        else -> LinkOutcome.Nothing
    }
} catch (e: CancellationException) {
    throw e
} catch (e: SignupRefusal) {
    when (e.status) {
        // A token the entry by mail does not know: another kind of link the
        // tower mails under the same path. The browser shows it.
        404 -> LinkOutcome.Browser(entryLinkPage(token, tower.base))
        410 -> LinkOutcome.Failed(EntryProblem("mailentry.link_over", e.said))
        else -> LinkOutcome.Failed(EntryProblem("signup.error.generic", e.said))
    }
} catch (_: Throwable) {
    LinkOutcome.Failed(EntryProblem("signup.error.unreachable"))
}

/** Where a wait stands. */
data class EntryState(
    /** sent | undeliverable | to_create | building | approved | refused | expired | lost (the tower no longer knows the request). */
    val state: String = "sent",
    /** The households that know the address, once approved. */
    val households: List<EntryHousehold> = emptyList(),
    val chosen: EntryHousehold? = null,
    /** What the household asked: null, `pin_required` or `pin_to_choose`. */
    val question: String? = null,
    val problem: EntryProblem? = null,
    val busy: Boolean = false,
    /** Made, but its address does not answer from here yet. */
    val unanswered: Boolean = false,
    /** The member is in: the household is this device's, and they are signed in on it. */
    val entered: Boolean = false,
) {
    /** Nothing more comes from asking. */
    val stopped: Boolean get() = state in STOPPED
    /** The address is known to several Maurices: which one. */
    val choosing: Boolean get() = state == "approved" && chosen == null && households.size > 1

    private companion object { val STOPPED = setOf("undeliverable", "refused", "expired", "lost") }
}

/**
 * One wait (`MailWaitView`): asks the tower every few seconds what became of
 * the link, then presents the attestation to the household, with the PIN it
 * asks for or has the member choose.
 */
class MailEntryFlow(
    private val tower: SignupTower,
    private val session: Session,
    val poll: String,
    /** signup | enter | pin | invite. */
    val use: String,
    private val device: EntryDevice,
    /** The household asked from, chosen without asking when it knows the address. */
    private val preferred: String? = null,
    private val pause: suspend () -> Unit = { delay(3_000) },
    /**
     * The member is in. Called before anything is shown of it, and even when
     * the screen that waited is already gone: signing in replaces the welcome
     * screen, which cancels this wait at its next suspension — the request
     * kept on the device must be forgotten all the same, or the next visit
     * would open on a wait that is over.
     */
    private val onEntered: () -> Unit = {},
    /** Where the wait opens: `to_create` for a request the tower just handed over. */
    initial: String = "sent",
) {
    private val _state = MutableStateFlow(EntryState(state = initial))
    val state: StateFlow<EntryState> = _state.asStateFlow()

    /** The sign-up left from this request: an answer still in flight must not bring its form back. */
    private var signedUp = false

    /** The form of a request in `to_create` was sent: the same request goes on to the making. */
    fun signedUp() {
        signedUp = true
        _state.update { it.copy(state = "building") }
    }

    /** Runs until the member is in, or nothing more can come of the request. */
    suspend fun follow() {
        while (true) {
            val s = _state.value
            if (s.entered) return
            if (s.state != "approved" || s.chosen == null) {
                try {
                    val r = tower.request(poll)
                    _state.update { it.copy(state = if (signedUp && r.state == "to_create") it.state else r.state, households = r.households) }
                    if (r.state == "approved" && _state.value.chosen == null) {
                        val one = r.households.singleOrNull() ?: r.households.firstOrNull { same(it.server, preferred) }
                        if (one != null) choose(one)
                    }
                    if (_state.value.stopped || _state.value.entered) return
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SignupRefusal) {
                    if (e.status == 404) { _state.update { it.copy(state = "lost") }; return }
                } catch (_: Throwable) {
                    // Offline for a moment: ask again.
                }
            } else if (s.unanswered && s.question == null) {
                // Made, but its address does not answer from here yet.
                enter(s.chosen)
            }
            pause()
        }
    }

    suspend fun choose(household: EntryHousehold) {
        _state.update { it.copy(chosen = household) }
        enter(household)
    }

    /** The PIN typed: the member's own when one is asked, a new one (twice) when one is to be chosen. */
    suspend fun answer(pin: String, confirm: String = "") {
        val s = _state.value
        val household = s.chosen ?: return
        val p = pin.trim()
        if (s.question == "pin_to_choose") {
            val key = when {
                p.length !in 4..6 || !p.all { it.isDigit() } -> "pinsetup.invalid"
                p != confirm.trim() -> "pinsetup.mismatch"
                PinRules.tooEasy(p) -> "pinsetup.weak"
                else -> null
            }
            if (key != null) { _state.update { it.copy(problem = EntryProblem(key)) }; return }
            enter(household, newPin = p)
        } else enter(household, pin = p)
    }

    /** Present a fresh attestation to the household, with the PIN when there is one to give. */
    private suspend fun enter(household: EntryHousehold, pin: String? = null, newPin: String? = null) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, problem = null) }
        try {
            val server = MauriceInvitation.address(household.server) ?: household.server
            // A household just made answers the tower before it answers this
            // network: wait for it here rather than open on an error.
            val answers = try { session.health(server); true } catch (e: CancellationException) { throw e } catch (_: Throwable) { false }
            if (!answers) { _state.update { it.copy(unanswered = true) }; return }
            _state.update { it.copy(unanswered = false) }
            val attestation = tower.attest(poll, household.server, session.entryNonce(server))
            withContext(NonCancellable) {
                session.enterAttested(server, attestation, device, pin, newPin)
                onEntered()
            }
            _state.update { it.copy(entered = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            val wrong = runCatching { e.body?.get("wrong")?.jsonPrimitive?.booleanOrNull }.getOrNull() == true
            _state.update {
                when (e.code) {
                    "pin_required" -> it.copy(question = "pin_required", problem = if (wrong) EntryProblem("mailentry.pin_wrong") else null)
                    "pin_to_choose" -> it.copy(question = "pin_to_choose")
                    "pin_weak" -> it.copy(problem = EntryProblem("pinsetup.weak"))
                    "pin_format" -> it.copy(problem = EntryProblem("pinsetup.invalid"))
                    "unknown_member" -> it.copy(problem = EntryProblem("mailentry.error.unknown_member"))
                    else -> it.copy(problem = EntryProblem(when (e.status) {
                        429 -> "mailentry.error.limited"
                        0 -> "signup.error.unreachable"
                        else -> "mailentry.error.refused"
                    }))
                }
            }
        } catch (e: SignupRefusal) {
            // The ten minutes for asking the tower again are over.
            if (e.status == 410 || e.status == 409) _state.update { it.copy(state = "expired") }
            else _state.update { it.copy(problem = EntryProblem("signup.error.generic", e.said)) }
        } catch (_: Throwable) {
            _state.update { it.copy(problem = EntryProblem("signup.error.unreachable")) }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private fun same(a: String, b: String?): Boolean = b != null && a.trimEnd('/').equals(b.trimEnd('/'), ignoreCase = true)
}
