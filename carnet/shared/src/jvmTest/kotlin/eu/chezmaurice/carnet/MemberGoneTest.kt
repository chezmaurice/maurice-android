package eu.chezmaurice.carnet

import eu.chezmaurice.carnet.platform.Offline
import eu.chezmaurice.carnet.platform.forgetsCarnetOfThoseWhoLeave
import eu.chezmaurice.carnet.platform.offlineKey
import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.store.MemoryKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What Carnet kept for a member leaves the device with them, in an app whose
 * Carnet section was never opened since it started: the session is built as
 * the Maurice app builds it, and no screen is composed.
 */
class MemberGoneTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val http = HttpClient(MockEngine { request ->
        when (request.url.encodedPath) {
            "/api/health" -> respond("""{"status":"ok","setup_complete":true,"household":"Chez nous"}""", HttpStatusCode.OK, json)
            "/api/auth/login" -> respond("""{"user_id":"u1","token":"session-tok","role":"admin"}""", HttpStatusCode.OK, json)
            "/api/users/me" -> respond("""{"id":"u1","username":"camille","display_name":"Camille","avatar_color":"#000000","has_pin":true,"role":"admin"}""", HttpStatusCode.OK, json)
            "/api/users" -> respond("""[{"id":"u1","display_name":"Camille","avatar_color":"#000000","has_pin":true}]""", HttpStatusCode.OK, json)
            else -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
        }
    }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) }; install(HttpTimeout) }

    private val written = mutableListOf<String>()

    @AfterTest fun clean() = written.forEach(Offline::delete)

    /** The member's scope and the files a previous launch left for them. */
    private suspend fun signedInWithFiles(): Pair<Session, String> {
        val session = Session(MemoryKeyValueStore(), "maurice", http)
        session.forgetsCarnetOfThoseWhoLeave()
        session.connect("maison.test")
        session.adminLogin("camille", "pw")
        val household = assertNotNull(session.state.value.current)
        val scope = "${household.id}#${assertNotNull(household.activeMemberId)}"
        for (purpose in listOf("shelf", "positions", "article-a1", "outbox")) {
            offlineKey(scope, purpose).also { written += it; Offline.write(it, """{"kept":"$purpose"}""") }
        }
        return session to scope
    }

    private fun assertGone(scope: String) {
        for (purpose in listOf("shelf", "positions", "article-a1")) assertFalse(Offline.exists(offlineKey(scope, purpose)), purpose)
        // What they had not sent yet waits for them, and is sent only as them.
        assertTrue(Offline.exists(offlineKey(scope, "outbox")))
    }

    /**
     * The tests above say it themselves; the apps must too, where they start.
     * Read in their sources: a launcher that stops saying it fails here.
     */
    @Test fun theAppsSayItWhereTheyStart() {
        val root = java.io.File(assertNotNull(System.getProperty("maurice.root")))
        for (launcher in listOf(
            "maurice/desktopApp/src/main/kotlin/eu/chezmaurice/maurice/main.kt",
            "maurice/androidApp/src/main/kotlin/eu/chezmaurice/maurice/MainActivity.kt",
        )) assertTrue("forgetsCarnetOfThoseWhoLeave()" in java.io.File(root, launcher).readText(), launcher)
    }

    @Test fun nothingIsWrittenInTheHomeOfWhoeverRunsTheTests() {
        assertTrue(System.getProperty("user.home").replace('\\', '/').endsWith("build/test-home"))
    }

    @Test fun signingOutErasesWhatCarnetKept() = runTest {
        val (session, scope) = signedInWithFiles()
        session.signOut()
        assertGone(scope)
    }

    @Test fun forgettingTheHouseholdErasesIt() = runTest {
        val (session, scope) = signedInWithFiles()
        session.disconnect(scope.substringBefore('#'))
        assertGone(scope)
    }

    @Test fun anAccountDeletedErasesIt() = runTest {
        val (session, scope) = signedInWithFiles()
        session.disconnectMember(scope.substringBefore('#'), scope.substringAfter('#'))
        assertGone(scope)
        assertEquals(null, session.state.value.activeMember)
    }
}
