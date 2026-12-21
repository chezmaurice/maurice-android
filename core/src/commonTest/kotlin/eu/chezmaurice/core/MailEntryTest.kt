package eu.chezmaurice.core

import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.signup.EntryDevice
import eu.chezmaurice.core.signup.EntryHousehold
import eu.chezmaurice.core.signup.EntryProblem
import eu.chezmaurice.core.signup.LinkOutcome
import eu.chezmaurice.core.signup.MailEntryFlow
import eu.chezmaurice.core.signup.MailEntryPoll
import eu.chezmaurice.core.signup.SavedEntry
import eu.chezmaurice.core.signup.SignupPoll
import eu.chezmaurice.core.signup.SignupTower
import eu.chezmaurice.core.signup.entryLinkToken
import eu.chezmaurice.core.signup.entryUnderWay
import eu.chezmaurice.core.signup.openEntryLink
import eu.chezmaurice.core.store.MemoryKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Entering a Maurice by mail (the server's docs/entry-by-mail.md; `MailEntryViews.swift`). */
class MailEntryTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val device = EntryDevice("phone", "Pixel 8")
    private val sent = mutableListOf<String>()

    /** What the tower says of the request, in turn; the last answer repeats. */
    private val requests = ArrayDeque<Pair<Int, String>>()
    /** What the household answers to an attestation, in turn; the last answer repeats. */
    private val attested = ArrayDeque<Pair<Int, String>>()
    private var attest = 200 to """{"attestation":"jws"}"""
    private var healthy = true
    private var nonces = 0

    private fun <T> ArrayDeque<T>.next(): T = if (size > 1) removeFirst() else first()

    private val http = HttpClient(MockEngine { request ->
        val body = request.body.toByteArray().decodeToString()
        val path = request.url.encodedPath
        sent += "${request.method.value} ${request.url.host}$path $body".trim()
        fun answer(a: Pair<Int, String>) = respond(a.second, HttpStatusCode.fromValue(a.first), json)
        if (request.url.host == "account.chezmaurice.eu") when {
            path == "/api/app/enter" -> answer(200 to """{"poll":"p1"}""")
            path == "/api/app/signup" -> answer(200 to """{"poll":"p1"}""")
            path == "/api/app/requests/p1" -> answer(requests.next())
            path == "/api/app/requests/p1/attest" -> answer(attest)
            path == "/api/app/links/open" -> answer(requests.next())
            path == "/api/app/invitations/exchange" -> answer(200 to """{"poll":"p-invite"}""")
            else -> answer(404 to """{"error":"not_found"}""")
        } else when (path) {
            "/api/health" -> if (healthy) answer(200 to """{"status":"ok","household":"Chez nous","entry":{"mail":true,"provider":null,"members":2}}""") else throw IllegalStateException("no such site")
            "/api/auth/nonce" -> answer(200 to """{"nonce":"n${++nonces}"}""")
            "/api/auth/attested" -> answer(attested.next())
            "/api/users/me" -> answer(200 to """{"id":"u9","display_name":"Odile","avatar_color":"#2c5aa0","has_pin":true,"role":"standard"}""")
            "/api/users" -> answer(200 to """[{"id":"u9","display_name":"Odile","has_pin":true}]""")
            else -> answer(404 to """{"error":"Not found"}""")
        }
    }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) }; install(HttpTimeout) }

    private val store = MemoryKeyValueStore()
    private val session = Session(store, "maurice", http)
    private val tower = SignupTower(http, "https://account.chezmaurice.eu", language = "fr")
    private var pauses = 0
    /** A wait goes on asking while the member reads a question: the test lets it turn a few times, then leaves. */
    private var forgotten = 0
    private fun flow(use: String = "enter", preferred: String? = null, initial: String = "sent") = MailEntryFlow(tower, session, "p1", use, device, preferred,
        pause = { if (++pauses > 12) throw CancellationException("the screen is gone") }, onEntered = { forgotten++ }, initial = initial)
    private suspend fun MailEntryFlow.followAWhile() { pauses = 0; try { follow() } catch (_: CancellationException) {} }

    private val one = """{"state":"approved","households":[{"server":"https://odile.chezmaurice.eu/","name":"odile","display_name":"Chez nous"}]}"""
    private val two = """{"state":"approved","households":[{"server":"https://odile.chezmaurice.eu","name":"odile","display_name":"Chez nous"},{"server":"https://martin.chezmaurice.eu","name":"martin"}]}"""
    private val session9 = 200 to """{"user_id":"u9","token":"tok9","role":"standard"}"""

    @Test fun aLinkIsAskedFor() = runTest {
        val poll = tower.enter("o@example.org", "fr", device, "pin")
        assertEquals("p1", poll.poll); assertNull(poll.review)
        assertEquals("""POST account.chezmaurice.eu/api/app/enter {"email":"o@example.org","lang":"fr","use":"pin","device":{"kind":"phone","label":"Pixel 8"},"speaks":["to_create"]}""", sent.single())
    }

    /** The mail, the click, and a member who is alone in their household: nothing more is asked. */
    @Test fun theClickIsEnoughForAMemberAlone() = runTest {
        requests += listOf(200 to """{"state":"sent"}""", 503 to "", 200 to """{"state":"building"}""", 200 to one)
        attested += session9
        val f = flow()
        f.follow()
        val s = f.state.value
        assertTrue(s.entered); assertNull(s.problem); assertNull(s.question)
        assertEquals(1, forgotten, "the request kept on the device is forgotten once in")
        val household = session.state.value.current!!
        assertEquals("https://odile.chezmaurice.eu", household.serverUrl)
        assertEquals("Chez nous", household.name)
        assertEquals("Odile", session.state.value.activeMember?.displayName)
        // The household's nonce, signed by the tower for the server as the tower named it, then presented with this install.
        assertTrue("""POST account.chezmaurice.eu/api/app/requests/p1/attest {"server":"https://odile.chezmaurice.eu/","nonce":"n1"}""" in sent)
        val presented = sent.single { "/api/auth/attested" in it }
        assertTrue(presented.startsWith("""POST odile.chezmaurice.eu/api/auth/attested {"attestation":"jws","device":{"kind":"phone","label":"Pixel 8","install_id":""""), presented)
        assertFalse("pin" in presented)
    }

    @Test fun thePinIsAskedThenGivenWithAFreshAttestation() = runTest {
        requests += 200 to one
        attested += listOf(
            401 to """{"error":"PIN required","code":"pin_required"}""",
            401 to """{"error":"Wrong PIN","code":"pin_required","wrong":true}""",
            session9,
        )
        val f = flow()
        f.choose(EntryHousehold("https://odile.chezmaurice.eu"))
        assertEquals("pin_required", f.state.value.question)
        assertNull(f.state.value.problem)
        f.answer("4821")
        assertEquals(EntryProblem("mailentry.pin_wrong"), f.state.value.problem)
        assertFalse(f.state.value.entered); assertEquals(0, forgotten)
        f.answer(" 4812 ")
        assertTrue(f.state.value.entered)
        assertEquals(3, nonces, "a nonce serves once")
        assertTrue(sent.last { "/api/auth/attested" in it }.endsWith(""""pin":"4812"}"""))
    }

    @Test fun aPinIsChosenWhereThereAreSeveralMembers() = runTest {
        requests += 200 to one
        attested += listOf(409 to """{"error":"Choose a PIN","code":"pin_to_choose"}""", 400 to """{"error":"Too easy","code":"pin_weak"}""", session9)
        val f = flow("invite")
        f.followAWhile()   // approved, one household: presented, and the household asks for a PIN to choose
        assertEquals("pin_to_choose", f.state.value.question)
        val before = sent.size
        f.answer("12", "12"); assertEquals(EntryProblem("pinsetup.invalid"), f.state.value.problem)
        f.answer("4812", "4813"); assertEquals(EntryProblem("pinsetup.mismatch"), f.state.value.problem)
        f.answer("1234", "1234"); assertEquals(EntryProblem("pinsetup.weak"), f.state.value.problem)
        assertEquals(before, sent.size, "nothing is sent for a PIN this app refuses itself")
        f.answer("7391", "7391"); assertEquals(EntryProblem("pinsetup.weak"), f.state.value.problem)   // the household's own refusal
        f.answer("4812", "4812")
        assertTrue(f.state.value.entered)
        assertTrue(sent.last { "/api/auth/attested" in it }.endsWith(""""new_pin":"4812"}"""))
    }

    @Test fun anAddressKnownToSeveralMauricesAsksWhichOne() = runTest {
        requests += 200 to two
        attested += session9
        val f = flow()
        f.followAWhile()
        assertTrue(f.state.value.choosing)
        assertNull(session.state.value.current)
        f.choose(f.state.value.households[1])
        assertTrue(f.state.value.entered)
        assertEquals("https://martin.chezmaurice.eu", session.state.value.current?.serverUrl)
    }

    /** A forgotten PIN asked from a household's own picker: that household, without asking. */
    @Test fun theHouseholdAskedFromIsChosenWithoutAsking() = runTest {
        requests += 200 to two
        attested += session9
        val f = flow("pin", preferred = "https://MARTIN.chezmaurice.eu/")
        f.follow()
        assertTrue(f.state.value.entered)
        assertEquals("https://martin.chezmaurice.eu", session.state.value.current?.serverUrl)
    }

    @Test fun aHouseholdJustMadeIsWaitedFor() = runTest {
        requests += 200 to one
        attested += session9
        healthy = false
        val f = flow("signup")
        f.choose(EntryHousehold("https://odile.chezmaurice.eu"))
        assertTrue(f.state.value.unanswered); assertFalse(f.state.value.entered)
        assertEquals(0, nonces, "nothing is asked of an address that does not answer yet")
        healthy = true
        f.follow()
        assertTrue(f.state.value.entered); assertFalse(f.state.value.unanswered)
    }

    @Test fun whatStopsAWait() = runTest {
        for (state in listOf("undeliverable", "refused", "expired")) {
            requests.clear(); requests += 200 to """{"state":"$state"}"""
            val f = flow(); f.follow()
            assertEquals(state, f.state.value.state); assertTrue(f.state.value.stopped)
        }
        requests.clear(); requests += 404 to """{"error":"not_found"}"""
        val lost = flow(); lost.follow()
        assertEquals("lost", lost.state.value.state)
    }

    @Test fun theTowerNoLongerAttestsAfterItsTenMinutes() = runTest {
        attest = 410 to """{"error":"gone"}"""
        val f = flow()
        f.choose(EntryHousehold("https://odile.chezmaurice.eu"))
        assertEquals("expired", f.state.value.state)
    }

    @Test fun aHouseholdThatDoesNotKnowTheAddressSaysSo() = runTest {
        attested += 404 to """{"error":"Unknown","code":"unknown_member"}"""
        val f = flow()
        f.choose(EntryHousehold("https://odile.chezmaurice.eu"))
        assertEquals(EntryProblem("mailentry.error.unknown_member"), f.state.value.problem)
        attested.clear(); attested += 429 to """{"error":"Too many"}"""
        f.choose(EntryHousehold("https://odile.chezmaurice.eu"))
        assertEquals(EntryProblem("mailentry.error.limited"), f.state.value.problem)
    }

    @Test fun theTokenOfAMailedLink() {
        assertEquals("tok_1-A", entryLinkToken("https://account.chezmaurice.eu/e/tok_1-A"))
        assertEquals("tok", entryLinkToken(" https://ACCOUNT.chezmaurice.eu/e/tok?x=1 "))
        // The page's "Open in the Maurice app" button: the same link under the app's scheme.
        assertEquals("tok", entryLinkToken("maurice://account.chezmaurice.eu/e/tok"))
        assertEquals("tok", entryLinkToken("http://localhost:8790/e/tok", "http://localhost:8790"))
        assertNull(entryLinkToken("https://account.chezmaurice.eu/e/"))
        assertNull(entryLinkToken("https://account.chezmaurice.eu/e/tok/more"))
        assertNull(entryLinkToken("https://account.chezmaurice.eu/?code=BETA"))
        assertNull(entryLinkToken("https://odile.chezmaurice.eu/e/tok"))
        assertNull(entryLinkToken("maurice://join?server=x&code=ABCD2345"))
    }

    /** No Maurice knows the address: the wait stops on the form, and goes on from it to the making. */
    @Test fun anUnknownAddressLeadsToMakingAMaurice() = runTest {
        requests += listOf(200 to """{"state":"sent"}""", 200 to """{"state":"to_create"}""")
        val f = flow()
        f.followAWhile()
        assertEquals("to_create", f.state.value.state)
        assertEquals(false, f.state.value.stopped)

        assertEquals("p1", tower.signupProved("p1", "Odile", "odile", "fr", device))
        assertEquals("""POST account.chezmaurice.eu/api/app/signup {"poll":"p1","first_name":"Odile","name":"odile","lang":"fr","device":{"kind":"phone","label":"Pixel 8"}}""", sent.last())
        // An answer still in flight says `to_create` once more: the form does not come back.
        f.signedUp()
        assertEquals("building", f.state.value.state)
        f.followAWhile()
        assertEquals("building", f.state.value.state)
        // Then the making, and the member is in.
        requests.clear(); requests += listOf(200 to """{"state":"building"}""", 200 to one)
        attested += session9
        pauses = 0
        f.follow()
        assertEquals(true, f.state.value.entered)
    }

    /** A request the tower just handed over opens on the form, not on "look in your mail". */
    @Test fun aRequestHandedOverOpensOnTheForm() {
        assertEquals("to_create", flow(initial = "to_create").state.value.state)
    }

    @Test fun aLinkOpenedWithNoWaitOnScreen() = runTest {
        val mine = SavedEntry("p1", "o@example.org", "enter")
        // This app's own request: the wait, which then finds it approved.
        requests += 200 to """{"state":"approved"}"""
        assertEquals(LinkOutcome.Wait(mine), openEntryLink(tower, "tok", mine, device))
        assertEquals("""POST account.chezmaurice.eu/api/app/links/open {"token":"tok","poll":"p1"}""", sent.last())
        // Another device's: the page "This device is waiting", in the browser.
        requests.clear(); requests += 200 to """{"page":"https://account.chezmaurice.eu/e/tok"}"""
        assertEquals(LinkOutcome.Browser("https://account.chezmaurice.eu/e/tok"), openEntryLink(tower, "tok", null, device))
        assertEquals("""POST account.chezmaurice.eu/api/app/links/open {"token":"tok"}""", sent.last())
        // An invitation: exchanged for a request already approved.
        requests.clear(); requests += 200 to """{"invite":true}"""
        assertEquals(LinkOutcome.Wait(SavedEntry("p-invite", "", "invite")), openEntryLink(tower, "tok", mine, device))
        assertEquals("""POST account.chezmaurice.eu/api/app/invitations/exchange {"token":"tok","device":{"kind":"phone","label":"Pixel 8"}}""", sent.last())
        // A token the entry by mail does not know: the browser's to show.
        requests.clear(); requests += 404 to """{"error":"not_found"}"""
        assertEquals(LinkOutcome.Browser("https://account.chezmaurice.eu/e/tok"), openEntryLink(tower, "tok", mine, device))
        // Used or expired: said in the app.
        requests.clear(); requests += 410 to """{"error":"gone"}"""
        assertEquals(LinkOutcome.Failed(EntryProblem("mailentry.link_over")), openEntryLink(tower, "tok", mine, device))
        // The link of a mail to an address no Maurice knows, asked with another request: that
        // request is this app's from here on, with the poll the answer gave.
        requests.clear(); requests += 200 to """{"create":{"poll":"p2","email":"new@example.org"}}"""
        assertEquals(LinkOutcome.Wait(SavedEntry("p2", "new@example.org", "enter"), taken = true), openEntryLink(tower, "tok", mine, device))
        // Opened elsewhere than asked, with nothing under way here.
        requests.clear(); requests += 200 to """{"state":"approved"}"""
        assertIs<LinkOutcome.Nothing>(openEntryLink(tower, "tok", null, device))
    }

    @Test fun theReviewInstanceTakesAWordInsteadOfAMail() = runTest {
        attested += session9   // unused: the review route answers below
        val review = HttpClient(MockEngine { request ->
            sent += "${request.method.value} ${request.url.encodedPath} ${request.body.toByteArray().decodeToString()}"
            when (request.url.encodedPath) {
                "/api/auth/review" -> respond("""{"user_id":"u9","token":"tok9"}""", HttpStatusCode.OK, json)
                "/api/health" -> respond("""{"status":"ok","household":"Review"}""", HttpStatusCode.OK, json)
                "/api/users/me" -> respond("""{"id":"u9","display_name":"Demo"}""", HttpStatusCode.OK, json)
                else -> respond("[]", HttpStatusCode.OK, json)
            }
        }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) }; install(HttpTimeout) }
        val s = Session(MemoryKeyValueStore(), "maurice", review)
        val member = s.enterReview("https://appreview.chezmaurice.eu", "demo@example.org", "a-long-word")
        assertEquals("Demo", member.displayName)
        assertEquals("Review", s.state.value.current?.name)
        assertEquals("""POST /api/auth/review {"email":"demo@example.org","word":"a-long-word"}""", sent.first())
    }

    @Test fun anEntryUnderWayIsKeptAcrossLaunches() {
        assertNull(entryUnderWay(store))
        SignupPoll.save(store, "p-signup"); SignupPoll.saveEmail(store, "m@example.org")
        assertEquals(SavedEntry("p-signup", "m@example.org", "signup"), entryUnderWay(store))
        MailEntryPoll.save(store, SavedEntry("p1", "o@example.org", "pin"))
        assertEquals(SavedEntry("p1", "o@example.org", "pin"), MailEntryPoll.saved(store))
        assertEquals("pin", entryUnderWay(store)?.use, "an entry asked for comes before a sign-up")
        MailEntryPoll.save(store, null)
        assertNull(MailEntryPoll.saved(store))
    }
}
