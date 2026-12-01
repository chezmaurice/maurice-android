package eu.chezmaurice.core

import eu.chezmaurice.core.chat.RoomEvent
import eu.chezmaurice.core.chat.parseRoomEvent
import eu.chezmaurice.core.composer.ComposerApi
import eu.chezmaurice.core.composer.ComposerStore
import eu.chezmaurice.core.composer.ItemType
import eu.chezmaurice.core.composer.SearchEntry
import eu.chezmaurice.core.composer.tableKeyPath
import eu.chezmaurice.core.model.ConversationDetail
import eu.chezmaurice.core.model.Message
import eu.chezmaurice.core.model.RoomLine
import eu.chezmaurice.core.model.before
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.MauriceJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A room's table and the lines of its thread that are not messages (30 November 2026). */
class RoomTableTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val entry = """{"key":"fiche:articles/fr/dune-fiche","item":{"type":"fiche","id":"articles/fr/dune-fiche"},"title":"Dune","added_by":{"id":"u2","display_name":"Ben","avatar_color":"#aa3300"},"added_at":"2026-11-30 10:00:00"}"""

    @Test fun aConversationCarriesItsLinesAndAnOlderServerNone() {
        val detail = MauriceJson.decodeFromString(ConversationDetail.serializer(), """
            {"id":"c1","messages":[],"participants":[],"events":[
              {"id":"e1","kind":"table_added","actor":{"id":"u2","display_name":"Ben","avatar_color":null},
               "data":{"item":{"type":"book","id":42,"title":"Dune"}},"created_at":"2026-11-30 10:00:00"},
              {"id":"e2","kind":"joined","actor":{"id":"u1","display_name":"Ana","avatar_color":"#111111"},
               "data":{"member":{"id":"u3","display_name":"Cy"}},"created_at":"2026-11-30 10:05:00"}]}
        """)
        val lines = detail.events!!
        assertEquals(listOf("table_added", "joined"), lines.map { it.kind })
        assertEquals("42", lines[0].data.item?.id?.content)
        assertTrue(lines[0].aboutTable)
        assertEquals("Cy", lines[1].data.member?.displayName)
        assertNull(MauriceJson.decodeFromString(ConversationDetail.serializer(), """{"id":"c1"}""").events)
    }

    @Test fun eachLineHasOnePlaceAmongTheMessages() {
        fun line(id: String, at: String) = RoomLine(id, "joined", createdAt = at)
        fun message(id: String, at: String) = Message(id = id, role = "user", content = "", createdAt = at)
        val messages = listOf(message("m1", "2026-11-30 10:00:00"), message("m2", "2026-11-30 11:00:00"), message("local-1", ""))
        val lines = listOf(line("a", "2026-11-30 09:00:00"), line("b", "2026-11-30 10:30:00"), line("c", "2026-11-30 11:00:00"), line("d", "2026-11-30 12:00:00"))
        assertEquals(listOf("a"), lines.before(0, messages).map { it.id })
        assertEquals(listOf("b", "c"), lines.before(1, messages).map { it.id })
        // The member's own message, not yet dated, takes none: the newest come after everything.
        assertEquals(emptyList(), lines.before(2, messages))
        assertEquals(listOf("d"), lines.before(3, messages).map { it.id })
        assertEquals(listOf("a", "b", "c", "d"), lines.before(0, emptyList()).map { it.id })
    }

    @Test fun theSocketSaysALineAndTheTable() {
        val line = parseRoomEvent("""{"type":"event","event":{"id":"e1","kind":"left","actor":{"id":"u2","display_name":"Ben"},"data":{},"created_at":"x"}}""")
        assertEquals("left", assertIs<RoomEvent.Line>(line).line.kind)
        val table = assertIs<RoomEvent.Table>(parseRoomEvent("""{"type":"table","table":[$entry]}""")).table
        assertEquals("Ben", table.single().addedBy.displayName)
        assertNull(table.single().entry)
        val card = MauriceJson.decodeFromString(RoomLine.serializer(), """{"id":"e9","kind":"table_added","actor":{"id":"u2","display_name":"Ben"},
            "data":{"item":{"type":"fiche","id":"books/fr/dune-fiche","title":"Dune","collection":"books","image":"/api/garden-images/x.jpg"}},"created_at":"x"}""")
        assertEquals("fiche:books/fr/dune-fiche", card.entryCard?.key)
        assertNull(assertIs<RoomEvent.Line>(line).line.entryCard)
        val state = MauriceJson.decodeFromString(eu.chezmaurice.core.model.CarnetState.serializer(), """{"in_carnet":{"ref":"books/fr/dune","web_path":"/fr/books/dune"},"can_add":false}""")
        assertEquals("books/fr/dune", state.inCarnet?.ref)
        assertEquals("fiche%3Aarticles%2Ffr%2Fdune%2Dfiche", tableKeyPath(table.single().key))
    }

    @Test fun inARoomAnItemAddedAsksWhoItIsFor() = runTest {
        val sent = mutableListOf<String>()
        val http = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            sent += "${request.method.value} $path " + ((request.body as? TextContent)?.text ?: "")
            when {
                request.method == HttpMethod.Post && path.endsWith("/table") -> respond("""{"entry":$entry,"table":[$entry]}""", HttpStatusCode.Created, json)
                request.method == HttpMethod.Delete -> respond("""{"table":[]}""", HttpStatusCode.OK, json)
                path.endsWith("/table") -> respond("""{"table":[]}""", HttpStatusCode.OK, json)
                path.endsWith("/weigh") -> respond("""{"items":[],"total":0,"over":false,"tier":"light"}""", HttpStatusCode.OK, json)
                else -> respond("""{"items":[]}""", HttpStatusCode.OK, json)
            }
        }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) } }
        val store = ComposerStore(ComposerApi(ApiClient("https://maison.test", "t", http)), CoroutineScope(Dispatchers.Default.limitedParallelism(1)))
        val dune = SearchEntry(ItemType.Fiche, "articles/fr/dune-fiche", "Dune")

        // Alone: no question.
        store.bind("c1")
        store.add(dune)
        assertNull(store.state.value.askToShare)
        assertTrue(store.state.value.has(dune.id))
        store.remove(dune.id)

        // Several people: asked, and nothing is added until answered.
        store.setRoom(isRoom = true, iOpened = false)
        withContext(Dispatchers.Default) { withTimeout(5_000) { store.state.first { it.tableAvailable } } }
        store.add(dune)
        assertEquals(dune, store.state.value.askToShare)
        assertTrue(store.state.value.items.isEmpty())
        store.dismissAsk()
        assertTrue(store.state.value.items.isEmpty())

        // Shared: on the table, not in the member's own context, and not asked about again.
        store.add(dune)
        store.share(dune)
        assertNull(store.state.value.askToShare)
        assertEquals(listOf("fiche:articles/fr/dune-fiche"), store.state.value.table.map { it.key })
        assertTrue(store.state.value.items.isEmpty())
        assertTrue(sent.any { it.startsWith("POST /api/v1/composer/context/c1/table ") && it.contains(""""item":{"type":"fiche"""") })
        store.add(dune)
        assertNull(store.state.value.askToShare)

        store.takeOff("fiche:articles/fr/dune-fiche")
        assertTrue(store.state.value.table.isEmpty())
        assertTrue(sent.any { it.startsWith("DELETE /api/v1/composer/context/c1/table/fiche%3Aarticles%2Ffr%2Fdune%2Dfiche") })

        // Kept for oneself: as before.
        store.add(dune)
        store.keep(dune)
        assertTrue(store.state.value.has(dune.id))
        withContext(Dispatchers.Default) { withTimeout(5_000) { store.state.first { s -> s.items.size == 1 } } }
    }

    @Test fun aServerWithoutTheTableAsksNothingAndAFailedShareKeepsTheItem() = runTest {
        var tableAnswers = HttpStatusCode.NotFound
        val http = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            when {
                request.method == HttpMethod.Post && path.endsWith("/table") -> respond("""{"error":"down"}""", HttpStatusCode.BadGateway, json)
                path.endsWith("/table") -> if (tableAnswers == HttpStatusCode.OK) respond("""{"table":[]}""", HttpStatusCode.OK, json) else respond("""{"error":"Not found","code":"unknown_route"}""", tableAnswers, json)
                path.endsWith("/weigh") -> respond("""{"items":[],"total":0,"over":false,"tier":"light"}""", HttpStatusCode.OK, json)
                else -> respond("""{"items":[]}""", HttpStatusCode.OK, json)
            }
        }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) } }
        val store = ComposerStore(ComposerApi(ApiClient("https://maison.test", "t", http)), CoroutineScope(Dispatchers.Default.limitedParallelism(1)))
        val dune = SearchEntry(ItemType.Fiche, "articles/fr/dune-fiche", "Dune")

        // An older household: a room all the same, but nothing is asked.
        store.bind("c1")
        store.setRoom(isRoom = true, iOpened = false)
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(300) }
        store.add(dune)
        assertNull(store.state.value.askToShare)
        assertTrue(store.state.value.has(dune.id))

        // The table is there, the share is refused: said, and the item kept for the member.
        tableAnswers = HttpStatusCode.OK
        store.bind("c2")
        store.setRoom(isRoom = true, iOpened = false)
        withContext(Dispatchers.Default) { withTimeout(5_000) { store.state.first { it.tableAvailable } } }
        store.add(dune)
        assertEquals(dune, store.state.value.askToShare)
        store.share(dune)
        assertEquals("Dune", store.state.value.shareFailed)
        assertTrue(store.state.value.has(dune.id))
        assertTrue(store.state.value.table.isEmpty())
        store.dismissShareFailed()
        assertNull(store.state.value.shareFailed)
    }

    /** Hugo, 1 December 2026: the page shared from a browser is the sharer's and the conversation's own. */
    @Test fun savingALinkCardNamesItsConversation() = runTest {
        val bodies = mutableListOf<String>()
        val http = HttpClient(MockEngine { request ->
            if (request.method == HttpMethod.Post && request.url.encodedPath == "/api/v1/links/carnet") {
                bodies += (request.body as TextContent).text
                respond("""{"in_carnet":{"ref":"articles/fr/dune","web_path":"/carnet/articles/dune"},"can_add":false}""", HttpStatusCode.Created, json)
            } else respond("""{"items":[],"table":[],"total":0,"over":false,"tier":"light"}""", HttpStatusCode.OK, json)
        }) { expectSuccess = false; install(ContentNegotiation) { json(MauriceJson) } }
        val store = ComposerStore(ComposerApi(ApiClient("https://maison.test", "t", http)), CoroutineScope(Dispatchers.Default.limitedParallelism(1)))

        // Outside a conversation, the address alone.
        assertEquals("articles/fr/dune", store.addLinkToCarnet("https://example.org/dune")?.ref)
        store.bind("c7")
        assertEquals("articles/fr/dune", store.addLinkToCarnet("https://example.org/dune")?.ref)
        val sent = bodies.map { MauriceJson.parseToJsonElement(it).jsonObject }
        assertEquals(listOf(null, "c7"), sent.map { it["conversation_id"]?.jsonPrimitive?.content })
        assertTrue(sent.all { it["url"]?.jsonPrimitive?.content == "https://example.org/dune" })
    }
}
