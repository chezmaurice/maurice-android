package eu.chezmaurice.core

import eu.chezmaurice.core.carnet.gardenImageUrl
import eu.chezmaurice.core.net.HouseholdImages
import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.session.SessionClosures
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The apps' part of the security work of 2 December 2026: the garden opens
 * with a one-time code (INV-AUTH-12), signing out takes the device off the
 * push list and closes the session (INV-ISO-10), and covers go with the
 * session (INV-ISO-09).
 */
class SecurityBlockBTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val log = mutableListOf<String>()
    /** What `/login/code` answers; null: the route is not there (404). */
    private var codeStatus: HttpStatusCode? = HttpStatusCode.OK
    private var offline = false
    private var logins = 0
    /** When set, the logout waits for it: a screen can go away meanwhile. */
    private var logoutGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    private val http = HttpClient(MockEngine { request ->
        if (offline) throw RuntimeException("offline")
        val auth = request.headers[HttpHeaders.Authorization]
        log += "${request.method.value} ${request.url.encodedPath}${request.url.encodedQuery.takeIf { it.isNotEmpty() }?.let { "?$it" } ?: ""} $auth"
        request.body.toByteArray()
        when (request.url.encodedPath) {
            "/api/health" -> respond("""{"status":"ok","setup_complete":true,"household":"Chez nous"}""", HttpStatusCode.OK, json)
            "/api/auth/login" -> { logins++; respond("""{"user_id":"u1","token":"${if (logins == 1) "session-tok" else "session-tok$logins"}","role":"admin"}""", HttpStatusCode.OK, json) }
            "/api/users/me" -> respond("""{"id":"u1","username":"camille","display_name":"Camille","avatar_color":"#000000","has_pin":true,"role":"admin"}""", HttpStatusCode.OK, json)
            "/api/users" -> respond("""[{"id":"u1","display_name":"Camille","avatar_color":"#000000","has_pin":true}]""", HttpStatusCode.OK, json)
            "/api/users/me/mcp-token" -> respond("""{"rawToken":"maur_secret","raw_token":"maur_secret"}""", HttpStatusCode.OK, json)
            "/login/code" -> when (val status = codeStatus) {
                null -> respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
                HttpStatusCode.OK -> respond("""{"code":"one-time","expires_in":60}""", status, json)
                else -> respond("""{"error":"no"}""", status, json)
            }
            "/api/auth/logout" -> { logoutGate?.await(); respond("""{"ok":true}""", HttpStatusCode.OK, json) }
            else -> if (request.url.encodedPath.startsWith("/api/users/me/device-token")) respond("""{"ok":true}""", HttpStatusCode.OK, json)
            else respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
        }
    }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) }; install(HttpTimeout) }

    private val store = MemoryKeyValueStore()

    private suspend fun signedIn(): Session {
        val session = Session(store, "maurice", http)
        session.connect("maison.test")
        session.adminLogin("camille", "pw")
        log.clear()
        return session
    }

    @AfterTest fun reset() { HouseholdImages.current = null }

    @Test fun theGardenOpensWithAOneTimeCodeNeverTheToken() = runTest {
        val session = signedIn()
        val url = assertNotNull(session.signedInUrl("/g/camille/fr/", theme = "manuscript"))
        assertEquals("https://maison.test/login?code=one-time&theme=manuscript&to=%2Fg%2Fcamille%2Ffr%2F", url)
        assertFalse("maur_" in url)
        assertTrue(log.any { it == "POST /login/code Bearer maur_secret" }, log.toString())
    }

    @Test fun aHouseholdWithoutTheRouteGetsTheOldLink() = runTest {
        codeStatus = null
        val session = signedIn()
        assertEquals("https://maison.test/login?token=maur_secret&to=%2Fg%2F", session.signedInUrl("/g/"))
    }

    @Test fun aRefusedGardenTokenOpensTheBarePageAndKeepsTheMemberSignedIn() = runTest {
        codeStatus = HttpStatusCode.Unauthorized
        val session = signedIn()
        assertEquals("https://maison.test/g/", session.signedInUrl("/g/"))
        assertEquals("u1", session.state.value.activeMember?.id, "a 401 on /login/code is not the session's")
    }

    @Test fun signingOutTakesTheDeviceOffThePushListThenClosesTheSession() = runTest {
        val session = signedIn()
        session.registerPush("https://push.example/ep/1", "p", "a")
        log.clear()
        session.signOut()
        assertEquals(
            listOf(
                "DELETE /api/users/me/device-token/https%3A%2F%2Fpush.example%2Fep%2F1 Bearer session-tok",
                "POST /api/auth/logout Bearer session-tok",
            ),
            log,
        )
        assertTrue(session.closures.pending.isEmpty())
    }

    @Test fun offlineBothAreOwedAndSentAtTheNextStart() = runTest {
        val session = signedIn()
        session.registerPush("https://push.example/ep/1", "p", "a")
        offline = true
        session.disconnect(session.state.value.current!!.id)
        assertEquals("https://push.example/ep/1", session.closures.pending.single().push)
        offline = false
        log.clear()
        // Another launch, reading the same (encrypted) store.
        Session(store, "maurice", http).closures.flush()
        assertEquals(2, log.size, log.toString())
        assertTrue(log[0].startsWith("DELETE /api/users/me/device-token/"))
        assertTrue(log[1].startsWith("POST /api/auth/logout"))
        assertTrue(Session(store, "maurice", http).closures.pending.isEmpty())
    }

    @Test fun anUnregistrationTheServerCouldNotDoIsTriedAgain() {
        assertEquals(SessionClosures.Outcome.Closed, SessionClosures.unregisterOutcome(200))
        assertEquals(SessionClosures.Outcome.Closed, SessionClosures.unregisterOutcome(404))
        assertEquals(SessionClosures.Outcome.Closed, SessionClosures.unregisterOutcome(401))
        assertEquals(SessionClosures.Outcome.Retry, SessionClosures.unregisterOutcome(502))
        assertEquals(SessionClosures.Outcome.Retry, SessionClosures.unregisterOutcome(429))
    }

    @Test fun coversGoWithTheSessionToTheHouseholdOnly() {
        HouseholdImages.current = "https://maison.test" to "session-tok"
        val cover = assertNotNull(gardenImageUrl("https://maison.test", "/images/camille/resources/dune.jpg"))
        assertEquals("Bearer session-tok", HouseholdImages.authorization(cover))
        assertEquals(null, HouseholdImages.authorization("https://covers.example.org/dune.jpg"))
    }

    @Test fun aSignOutGoesThroughEvenWhenTheScreenThatAskedGoesAway() = runTest {
        val session = signedIn()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>().also { logoutGate = it }
        val screen = kotlinx.coroutines.CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
        screen.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { session.signOut() }
        testScheduler.advanceUntilIdle()
        assertEquals(null, session.state.value.activeMember, "out at once")
        // The settings screen leaves with the member, cancelling what it launched.
        screen.cancel()
        gate.complete(Unit)
        // The mock engine answers on threads of its own: wait for it, in real time.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeoutOrNull(5_000) { while (session.closures.pending.isNotEmpty()) kotlinx.coroutines.delay(20) }
        }
        assertTrue(log.any { it.startsWith("POST /api/auth/logout") }, log.toString())
        assertTrue(session.closures.pending.isEmpty(), "closed, not left owed")
    }


    @Test fun aNewLoginClosesTheSessionItReplaces() = runTest {
        val session = signedIn()
        session.adminLogin("camille", "pw")
        assertTrue(log.contains("POST /api/auth/logout Bearer session-tok"), log.toString())
        assertFalse(log.any { it.startsWith("POST /api/auth/logout Bearer session-tok2") }, "the new one stays")
        assertTrue(session.closures.pending.isEmpty())
        assertEquals("u1", session.state.value.activeMember?.id)
    }

    @Test fun aSessionTheServerNoLongerKnowsLeavesTheQueue() = runTest {
        // Each pass answers as the server does for a session it no longer knows: 401.
        var sent = 0
        val closures = SessionClosures(MemoryKeyValueStore(), "k", { 0L }) { sent++; SessionClosures.outcome(401, """{"error":"Unauthorized"}""") }
        closures.record("https://maison.test", "gone")
        closures.flush()
        closures.flush()
        assertEquals(1, sent, "sent once, never again")
        assertTrue(closures.pending.isEmpty())
    }

}
