package eu.chezmaurice.core

import eu.chezmaurice.core.consent.AiConsentAnswer
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.settings.AdminModelsApi
import eu.chezmaurice.core.settings.AdminProvider
import eu.chezmaurice.core.settings.OwnKeyRefusal
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** A provider on the admin's own key: what is sent, and how each refusal reads. */
class OwnKeyProviderTest {
    private val sent = mutableListOf<String>()

    private fun api(status: HttpStatusCode, body: String) = AdminModelsApi(
        ApiClient("https://maison.test", "t", HttpClient(MockEngine { request ->
            sent += "${request.method.value} ${request.url.encodedPath} ${(request.body as? TextContent)?.text}"
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }) {
            expectSuccess = false
            install(ContentNegotiation) { json(MauriceJson) }
        }),
    )

    @Test fun aKeyThatWorksIsInPlaceAtOnce() = runTest {
        val now = api(HttpStatusCode.OK, """{"current":"inference-coop","pending":null,"can_change":true,"providers":["lyceum","mistral","scaleway"],"own_key_providers":["inference-coop"]}""")
            .setOwnKey("inference-coop", " a-test-key\n")
        assertEquals(listOf("""POST /api/admin/provider {"provider":"inference-coop","key":"a-test-key"}"""), sent)
        assertEquals("inference-coop", now.current)
        assertNull(now.pending)
        assertEquals(listOf("inference-coop"), now.ownKeyProviders)
        assertFalse("inference-coop" in now.providers)
    }

    @Test fun eachRefusalIsReadFromItsCodeAndNoneEndsTheSession() = runTest {
        for ((status, code, refusal) in listOf(
            Triple(400, "key_missing", OwnKeyRefusal.Missing),
            Triple(422, "key_refused", OwnKeyRefusal.Refused),
            Triple(502, "key_unchecked", OwnKeyRefusal.Unchecked),
            Triple(409, "busy", OwnKeyRefusal.Busy),
            Triple(409, "not_hosted", OwnKeyRefusal.NotHosted),
        )) {
            val e = assertFailsWith<ApiError> { api(HttpStatusCode.fromValue(status), """{"error":"x","code":"$code"}""").setOwnKey("inference-coop", "k") }
            assertEquals(refusal, OwnKeyRefusal.of(e))
            assertFalse(e.endsSession)
        }
        val other = assertFailsWith<ApiError> { api(HttpStatusCode.InternalServerError, """{"error":"x"}""").setOwnKey("inference-coop", "k") }
        assertNull(OwnKeyRefusal.of(other))
    }

    @Test fun anOlderServerOffersNone() {
        assertEquals(emptyList(), MauriceJson.decodeFromString(AdminProvider.serializer(), """{"current":"mistral","can_change":true,"providers":["mistral"]}""").ownKeyProviders)
        assertEquals(emptyList(), MauriceJson.decodeFromString(AiConsentAnswer.serializer(), """{"provider_to_choose":true,"offered":["mistral"]}""").offeredOwnKey)
        assertEquals(listOf("inference-coop"), MauriceJson.decodeFromString(AiConsentAnswer.serializer(), """{"provider_to_choose":true,"offered":["mistral"],"offered_own_key":["inference-coop"]}""").offeredOwnKey)
    }
}
