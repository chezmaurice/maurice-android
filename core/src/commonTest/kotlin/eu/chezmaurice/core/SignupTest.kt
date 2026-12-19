package eu.chezmaurice.core

import eu.chezmaurice.core.signup.EntryDevice
import eu.chezmaurice.core.signup.SignupPoll
import eu.chezmaurice.core.signup.SignupRefusal
import eu.chezmaurice.core.signup.SignupTower
import eu.chezmaurice.core.store.MemoryKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** « Créer mon Maurice »: the tower's form and the wait (`SignupViews.swift`, cc5b99d). */
class SignupTest {
    private val sent = mutableListOf<String>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** The tower answers each request in turn from [answers]: (status, body), or a thrown error for null. */
    private fun tower(vararg answers: Pair<Int, String>?): SignupTower {
        val queue = ArrayDeque(answers.toList())
        return SignupTower(HttpClient(MockEngine { request ->
            val body = (request.body as? TextContent)?.text.orEmpty()
            sent += "${request.method.value} ${request.url.encodedPathAndQuery} ${request.headers["Accept-Language"].orEmpty()} $body".trim()
            val (status, text) = queue.removeFirst() ?: throw IllegalStateException("offline")
            respond(text, HttpStatusCode.fromValue(status), json)
        }), "https://account.chezmaurice.eu/", language = "fr")
    }

    @Test fun theZoneIsTheTowersParent() {
        assertEquals("chezmaurice.eu", tower().zone)
        assertEquals("localhost", SignupTower(HttpClient(MockEngine { respond("") }), "http://localhost:8080").zone)
    }

    @Test fun theAddressIsAskedAbout() = runTest {
        val check = tower(200 to """{"ok":false,"name":"martin","reason":"taken"}""").checkName("martin")
        assertEquals("GET /api/names/martin fr", sent.single())
        assertEquals("taken", check.reason)
    }

    @Test fun suggestionsAreTheFreeOnesFourAtMost() = runTest {
        val names = tower(200 to """{"suggestions":[{"name":"jean","ok":false},{"name":"jean1","ok":true},{"name":"chez-jean","ok":true},{"name":"jean-m","ok":true},{"name":"jeanne","ok":true},{"name":"jj","ok":true}]}""")
            .suggest("Jean Marc")
        assertEquals("GET /api/suggest?q=Jean%20Marc fr", sent.single())
        assertEquals(listOf("jean1", "chez-jean", "jean-m", "jeanne"), names)
    }

    @Test fun theFormIsSentAndAnswersTheSecret() = runTest {
        // No access code, no provider: the device is what tells the tower this app enters by mail.
        val poll = tower(200 to """{"poll":"p-123"}""").signup("Martin", "martin", "m@example.org", "fr", EntryDevice("phone", "Pixel 8"))
        assertEquals("""POST /api/app/signup fr {"first_name":"Martin","name":"martin","email":"m@example.org","lang":"fr","device":{"kind":"phone","label":"Pixel 8"}}""", sent.single())
        assertEquals("p-123", poll)
    }

    @Test fun aRefusalCarriesItsCodeAndSentence() = runTest {
        val device = EntryDevice("phone", "Pixel 8")
        val e = assertFailsWith<SignupRefusal> {
            tower(409 to """{"error":"taken","message":"Cette adresse est prise."}""").signup("Martin", "martin", "m@example.org", "fr", device)
        }
        assertEquals("taken", e.code); assertEquals("Cette adresse est prise.", e.said)
        val bare = assertFailsWith<SignupRefusal> { tower(502 to "<html>").signup("X", "x", "x@y", "fr", device) }
        assertEquals("http_502", bare.code); assertNull(bare.said)
    }

    @Test fun theSecretIsKeptAcrossLaunches() {
        val store = MemoryKeyValueStore()
        assertNull(SignupPoll.saved(store))
        SignupPoll.save(store, "p-123")
        SignupPoll.saveEmail(store, "m@example.org")
        assertEquals("p-123", SignupPoll.saved(store))
        assertEquals("m@example.org", SignupPoll.email(store))
        SignupPoll.save(store, null)
        assertNull(SignupPoll.saved(store))
        assertNull(SignupPoll.email(store), "the address goes with the secret")
        // One an earlier version left in the preferences moves to the secrets on the first read.
        store.put("maurice.signup.poll", "p-old")
        assertEquals("p-old", SignupPoll.saved(store))
        assertNull(store.get("maurice.signup.poll"))
        assertEquals("p-old", store.getSecret("maurice.signup.poll"))
    }
}
