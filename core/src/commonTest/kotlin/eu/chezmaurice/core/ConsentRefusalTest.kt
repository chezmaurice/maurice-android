package eu.chezmaurice.core

import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.net.MauriceJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A refusal for want of consent to the AI providers, as an app that asks the question itself hears it (Carnet). */
class ConsentRefusalTest {
    private fun client(status: HttpStatusCode, body: String, refused: (() -> String?)?) = ApiClient(
        "https://maison.test", "tok",
        HttpClient(MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }) {
            expectSuccess = false
            install(ContentNegotiation) { json(MauriceJson) }
        },
        onConsentRefused = refused,
    )

    @Test fun saidInTheAppsWordsAsTheCodeOrAsTheError() = runTest {
        for (body in listOf("""{"error":"Nothing was sent…","code":"ai_consent_required"}""", """{"error":"ai_consent_required"}""")) {
            var heard = 0
            val e = assertFailsWith<ApiError> {
                client(HttpStatusCode.Forbidden, body) { heard++; "Carnet's sentence" }.send(HttpMethod.Post, "/api/dictation")
            }
            assertEquals(1, heard)
            assertEquals("Carnet's sentence", e.shown)
            assertEquals("ai_consent_required", e.code)
        }
    }

    @Test fun leftAsTheServerSaidItWithoutWordsOfTheApps() = runTest {
        val e = assertFailsWith<ApiError> {
            client(HttpStatusCode.Forbidden, """{"error":"Nothing was sent…","code":"ai_consent_required"}""", null).send(HttpMethod.Post, "/api/dictation")
        }
        assertEquals(403, e.status)
        assertEquals("[403] Nothing was sent…", e.shown)
    }

    @Test fun anotherRefusalIsNotAboutConsent() = runTest {
        var heard = 0
        val e = assertFailsWith<ApiError> {
            client(HttpStatusCode.Forbidden, """{"error":"Admins only"}""") { heard++; "x" }.send(HttpMethod.Get, "/api/admin/models")
        }
        assertEquals(0, heard)
        assertEquals("Admins only", e.message)
    }
}
