package eu.chezmaurice.core

import eu.chezmaurice.core.chat.ChatApi
import eu.chezmaurice.core.chat.ChatController
import eu.chezmaurice.core.chat.DocumentNotice
import eu.chezmaurice.core.chat.DocumentSession
import eu.chezmaurice.core.chat.DocumentsApi
import eu.chezmaurice.core.chat.RoomEvent
import eu.chezmaurice.core.chat.answerCards
import eu.chezmaurice.core.chat.parseRoomEvent
import eu.chezmaurice.core.model.ConversationDetail
import eu.chezmaurice.core.model.ConversationDocument
import eu.chezmaurice.core.model.DataBlock
import eu.chezmaurice.core.model.DocumentCard
import eu.chezmaurice.core.model.DocumentRefusal
import eu.chezmaurice.core.model.RoomLine
import eu.chezmaurice.core.model.documentFileName
import eu.chezmaurice.core.model.told
import eu.chezmaurice.core.model.without
import eu.chezmaurice.core.model.written
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.net.MauriceJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.io.readByteArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A conversation's documents (15 December 2026): the list, the socket, a turn's cards, the server's refusals, the panel's session. */
class ConversationDocumentsTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val ndjson = headersOf(HttpHeaders.ContentType, "application/x-ndjson")
    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))

    private val ana = """{"id":"u1","display_name":"Ana","avatar_color":"#335577"}"""
    private val ben = """{"id":"u2","display_name":"Ben","avatar_color":null}"""

    /** A document as the server shapes it; [content] null for the lists. */
    private fun doc(id: String = "doc_1", version: Int = 1, title: String = "Letter", content: String? = null, editing: String? = null, via: String = "maurice") =
        """{"id":"$id","conversation_id":"c1","title":"$title",${content?.let { "\"content\":\"$it\"," }.orEmpty()}"version":$version,"chars":${content?.length ?: 12},
           "created_by":$ana,"created_at":"2026-12-15 09:00:00","updated_by":$ana,"updated_via":"$via","updated_at":"2026-12-15 09:00:00",
           "editing":${editing?.let { """{"by":$it,"until":"2026-12-15 09:02:00"}""" } ?: "null"}}"""

    private fun parsed(text: String) = MauriceJson.decodeFromString(ConversationDocument.serializer(), text)

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine(handler)) {
            expectSuccess = false
            install(ContentNegotiation) { json(MauriceJson) }
            install(HttpTimeout)
        }

    // ── The list ───────────────────────────────────────────

    @Test fun aConversationSaysWhichDocumentsItHoldsAndAnOlderHouseholdNothing() {
        val detail = MauriceJson.decodeFromString(ConversationDetail.serializer(), """{"id":"c1","messages":[],"participants":[],"documents":[${doc(editing = ben)}]}""")
        val only = detail.documents!!.single()
        assertEquals("Letter", only.title)
        assertNull(only.content)
        assertEquals("Ana", only.createdBy?.displayName)
        assertTrue(only.byMaurice)
        // Held by Ben: said to Ana, not to Ben himself.
        assertEquals("Ben", only.heldByOther("u1")?.displayName)
        assertNull(only.heldByOther("u2"))
        // The key is always there on a household that has documents, even empty; absent from an older one.
        assertEquals(emptyList(), MauriceJson.decodeFromString(ConversationDetail.serializer(), """{"id":"c1","documents":[]}""").documents)
        assertNull(MauriceJson.decodeFromString(ConversationDetail.serializer(), """{"id":"c1"}""").documents)
    }

    @Test fun theSocketSaysEveryChangeAndEveryHold() {
        val first = assertIs<RoomEvent.Document>(parseRoomEvent("""{"type":"document","document":${doc()}}""")).document
        var list: List<ConversationDocument>? = null
        // A household that has documents but had said nothing yet: the list begins.
        list = list.told(first)
        assertEquals(listOf("doc_1"), list.map { it.id })
        // Ben takes it: same version, someone holds it.
        list = list.told(parsed(doc(editing = ben)))
        assertEquals("Ben", list.single().editing?.by?.displayName)
        // He saves: a new version, nobody holds it.
        list = list.told(parsed(doc(version = 2, via = "member")))
        assertEquals(2, list.single().version)
        assertNull(list.single().editing)
        // A word about an older state, arriving late, changes nothing.
        assertEquals(2, list.told(parsed(doc(version = 1, editing = ben))).single().version)
        // A second document goes after the first.
        list = list.told(parsed(doc(id = "doc_2", title = "Plan")))
        assertEquals(listOf("doc_1", "doc_2"), list.map { it.id })
        val removed = assertIs<RoomEvent.DocumentRemoved>(parseRoomEvent("""{"type":"document_removed","id":"doc_1"}"""))
        assertEquals(listOf("doc_2"), list.without(removed.id)?.map { it.id })
        assertNull((null as List<ConversationDocument>?).without("doc_1"))
        // Neither is said without what it is about.
        assertNull(parseRoomEvent("""{"type":"document"}"""))
        assertNull(parseRoomEvent("""{"type":"document_removed"}"""))
    }

    @Test fun aTurnsCardUpdatesTheListBeforeTheSocketDoes() {
        fun card(version: Int, action: String = "created", title: String = "Letter") =
            MauriceJson.parseToJsonElement("""{"card":"document","action":"$action","document":{"id":"doc_1","title":"$title","version":$version,"chars":40}}""")
        // A conversation just created: nothing known, and the card makes the list.
        val made = (null as List<ConversationDocument>?).written(card(1))!!
        assertEquals(DocumentCard("doc_1", "Letter", 1, 40, "created"), DocumentCard.of(card(1)))
        assertEquals(1, made.single().version)
        assertTrue(made.single().byMaurice)
        // Maurice rewrote it for whoever held it: the hold is over, the rest is kept.
        val held = listOf(parsed(doc(editing = ben)))
        val rewritten = held.written(card(2, "rewritten", "Letter to the town hall"))!!.single()
        assertEquals(2, rewritten.version)
        assertEquals("Letter to the town hall", rewritten.title)
        assertNull(rewritten.editing)
        assertEquals("Ana", rewritten.createdBy?.displayName)
        // A card about a state the socket already told is no news.
        val known = listOf(parsed(doc(version = 3, editing = ben)))
        assertEquals(known, known.written(card(3, "edited")))
        // Another card is not about documents, and neither is one without an id.
        assertNull((null as List<ConversationDocument>?).written(MauriceJson.parseToJsonElement("""{"card":"fact","id":"f1"}""")))
        assertNull(DocumentCard.of(MauriceJson.parseToJsonElement("""{"card":"document","action":"created","document":{"title":"x"}}""")))
        // The card is drawn under the reply.
        assertEquals(1, listOf(DataBlock("write_document", card(1))).answerCards().size)
    }

    @Test fun aLineOfTheThreadSaysWhatSomeoneDidByHand() {
        val edited = MauriceJson.decodeFromString(RoomLine.serializer(), """{"id":"e1","kind":"document_edited","actor":$ben,
            "data":{"document":{"id":"doc_1","title":"Letter","version":3}},"created_at":"2026-12-15 10:00:00"}""")
        assertEquals("Letter", edited.data.document?.title)
        assertEquals("doc_1", edited.documentToOpen)
        val removed = edited.copy(kind = "document_removed")
        // A line about a document taken away opens nothing.
        assertNull(removed.documentToOpen)
        assertFalse(edited.aboutTable)
    }

    @Test fun anExportedFileIsNamedAfterTheDocument() {
        assertEquals("Lettre-à-la-mairie.docx", documentFileName("Lettre à la mairie", "docx"))
        assertEquals("Plan-2027.pdf", documentFileName("  Plan / 2027 !", "pdf"))
        assertEquals("document.md", documentFileName("…", "md"))
    }

    // ── What the server refuses ────────────────────────────

    @Test fun eachRefusalIsToldApart() = runTest {
        val http = client { request ->
            when (request.url.encodedPath.substringAfterLast('/')) {
                "stale" -> respond("""{"error":"stale","document":${doc(version = 4, content = "new text")}}""", HttpStatusCode.Conflict, json)
                "held" -> respond("""{"error":"being_edited","document":${doc(editing = ben)}}""", HttpStatusCode.Locked, json)
                "consent" -> respond("""{"error":"ai_consent","provider":{"id":"mistral","name":"Mistral"}}""", HttpStatusCode.Forbidden, json)
                "forbidden" -> respond("""{"error":"forbidden"}""", HttpStatusCode.Forbidden, json)
                "readonly" -> respond("""{"error":"read_only"}""", HttpStatusCode.Forbidden, json)
                "long" -> respond("""{"error":"too_long"}""", HttpStatusCode.PayloadTooLarge, json)
                "many" -> respond("""{"error":"too_many"}""", HttpStatusCode.Conflict, json)
                "gone" -> respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
                "older" -> respond("""{"error":"Not found","code":"unknown_route"}""", HttpStatusCode.NotFound, json)
                else -> respond("""{"error":"export_failed"}""", HttpStatusCode.InternalServerError, json)
            }
        }
        val api = DocumentsApi(ApiClient("https://maison.test", "t", http))
        suspend fun refusal(id: String) = DocumentRefusal.of(assertFailsWith<ApiError> { api.get("c1", id) })

        val stale = assertIs<DocumentRefusal.Stale>(refusal("stale"))
        assertEquals(4, stale.document?.version)
        assertEquals("new text", stale.document?.content)
        assertEquals("Ben", assertIs<DocumentRefusal.BeingEdited>(refusal("held")).document?.editing?.by?.displayName)
        assertEquals("Mistral", assertIs<DocumentRefusal.AiConsent>(refusal("consent")).provider)
        assertEquals(DocumentRefusal.Forbidden, refusal("forbidden"))
        assertEquals(DocumentRefusal.ReadOnly, refusal("readonly"))
        assertEquals(DocumentRefusal.TooLong, refusal("long"))
        assertEquals(DocumentRefusal.TooMany, refusal("many"))
        assertEquals(DocumentRefusal.Gone, refusal("gone"))
        // A household without the route is not a document taken away.
        assertIs<DocumentRefusal.Other>(refusal("older"))
        assertEquals("[500] export_failed", assertIs<DocumentRefusal.Other>(refusal("broken")).message)
    }

    // ── The routes ─────────────────────────────────────────

    @Test fun theRoutesAreAskedAsTheServerReadsThem() = runTest {
        val sent = mutableListOf<String>()
        val http = client { request ->
            val path = request.url.encodedPath
            sent += listOf(request.method.value, path + request.url.encodedQuery.let { if (it.isEmpty()) "" else "?$it" }, (request.body as? TextContent)?.text.orEmpty()).joinToString(" ").trim()
            when {
                path.endsWith("/export") -> respond("%PDF", HttpStatusCode.OK, headersOf(HttpHeaders.ContentDisposition, "attachment; filename=\"Letter.pdf\""))
                path.endsWith("/keep") -> respond("""{"note":{"id":"letter-2","locale":"fr","title":"Letter"}}""", HttpStatusCode.Created, json)
                path.endsWith("/versions") -> respond("""{"versions":[{"version":2,"title":"Letter","chars":9,"author":$ben,"via":"member","created_at":"2026-12-15 10:00:00"},
                    {"version":1,"title":"Letter","chars":4,"author":$ana,"via":"maurice","created_at":"2026-12-15 09:00:00"}]}""", HttpStatusCode.OK, json)
                path.endsWith("/versions/1") -> respond("""{"version":1,"title":"Letter","content":"Dear"}""", HttpStatusCode.OK, json)
                path.endsWith("/editing") && request.method == HttpMethod.Delete -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                request.method == HttpMethod.Delete -> respond("""{"ok":true}""", HttpStatusCode.OK, json)
                path.endsWith("/documents") && request.method == HttpMethod.Get -> respond("""{"documents":[${doc(content = "Dear")}]}""", HttpStatusCode.OK, json)
                path.endsWith("/documents") -> respond("""{"document":${doc(id = "doc_2", content = "")}}""", HttpStatusCode.Created, json)
                else -> respond("""{"document":${doc(version = 2, content = "Dear all")}}""", HttpStatusCode.OK, json)
            }
        }
        val api = DocumentsApi(ApiClient("https://maison.test", "t", http))
        assertEquals("Dear", api.list("c1").single().content)
        assertEquals("doc_2", api.create("c1", "Plan").id)
        assertEquals("Dear all", api.get("c1", "doc_1").content)
        api.hold("c1", "doc_1")
        api.save("c1", "doc_1", baseVersion = 1, title = "Letter", content = "Dear all")
        // A new title alone: the text is not sent, so it stays as it is.
        api.save("c1", "doc_1", baseVersion = 2, title = "Letter to Ben")
        api.release("c1", "doc_1")
        assertEquals(listOf(2, 1), api.versions("c1", "doc_1").map { it.version })
        assertEquals("Dear", api.version("c1", "doc_1", 1).content)
        api.restore("c1", "doc_1", version = 1, baseVersion = 2)
        assertEquals("letter-2", api.keep("c1", "doc_1").id)
        var file = ""
        api.export("c1", "doc_1", "pdf") { file = it.readRemaining().readByteArray().decodeToString() }
        assertEquals("%PDF", file)
        api.delete("c1", "doc_1")

        val base = "/api/conversations/c1/documents"
        assertEquals(
            listOf(
                "GET $base",
                """POST $base {"title":"Plan","content":""}""",
                "GET $base/doc_1",
                "POST $base/doc_1/editing {}",
                """PUT $base/doc_1 {"title":"Letter","content":"Dear all","base_version":1}""",
                """PUT $base/doc_1 {"title":"Letter to Ben","base_version":2}""",
                "DELETE $base/doc_1/editing",
                "GET $base/doc_1/versions",
                "GET $base/doc_1/versions/1",
                """POST $base/doc_1/versions/1/restore {"base_version":2}""",
                "POST $base/doc_1/keep {}",
                "GET $base/doc_1/export?format=pdf",
                "DELETE $base/doc_1",
            ),
            sent,
        )
    }

    // ── The panel's session ────────────────────────────────

    /** A household holding one document, which answers as the server does; [calls] is what it was asked. */
    private class Household(val test: ConversationDocumentsTest) {
        val calls = mutableListOf<String>()
        var version = 1
        var text = "Dear"
        var title = "Letter"
        /** Who holds the document: the display JSON of a person, or null. */
        var holder: String? = null
        var deleted = false
        var keepFails = false

        fun shaped(withText: Boolean = true) = test.doc(version = version, title = title, content = if (withText) text else null, editing = holder)

        val http = test.client { request ->
            val path = request.url.encodedPath.removePrefix("/api/conversations/c1/documents/doc_1")
            val body = (request.body as? TextContent)?.text?.let { MauriceJson.parseToJsonElement(it).jsonObject }
            calls += "${request.method.value} ${path.ifEmpty { "/" }}"
            val me = test.ana
            when {
                deleted -> respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, test.json)
                path == "/editing" && request.method == HttpMethod.Post ->
                    if (holder != null && holder != me) respond("""{"error":"being_edited","document":${shaped()}}""", HttpStatusCode.Locked, test.json)
                    else { holder = me; respond("""{"document":${shaped()}}""", HttpStatusCode.OK, test.json) }
                path == "/editing" -> { if (holder == me) holder = null; respond("""{"ok":true}""", HttpStatusCode.OK, test.json) }
                path == "/keep" ->
                    if (keepFails) respond("""{"error":"keep_failed"}""", HttpStatusCode.BadGateway, test.json)
                    else respond("""{"note":{"id":"letter","locale":"en","title":"$title"}}""", HttpStatusCode.Created, test.json)
                request.method == HttpMethod.Put -> when {
                    holder != null && holder != me -> respond("""{"error":"being_edited","document":${shaped()}}""", HttpStatusCode.Locked, test.json)
                    body!!["base_version"]!!.jsonPrimitive.content.toInt() != version -> respond("""{"error":"stale","document":${shaped()}}""", HttpStatusCode.Conflict, test.json)
                    else -> {
                        body["title"]?.jsonPrimitive?.content?.let { title = it }
                        body["content"]?.jsonPrimitive?.content?.let { text = it }
                        version += 1
                        holder = null
                        respond("""{"document":${shaped()}}""", HttpStatusCode.OK, test.json)
                    }
                }
                request.method == HttpMethod.Delete -> { deleted = true; respond("""{"ok":true}""", HttpStatusCode.OK, test.json) }
                else -> respond("""{"document":${shaped()}}""", HttpStatusCode.OK, test.json)
            }
        }

        val told = mutableListOf<ConversationDocument>()
        val gone = mutableListOf<String>()
        fun session(renewMillis: Long = 45_000) = DocumentSession(
            DocumentsApi(ApiClient("https://maison.test", "t", http)), "c1", "doc_1", test.scope,
            onChanged = { told += it }, onGone = { gone += it }, renewMillis = renewMillis,
        )
    }

    @Test fun byHandTheDocumentIsTakenHeldAndHandedBackBySaving() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session(renewMillis = 40)
        session.load()
        assertEquals("Dear", session.view.value.document?.content)

        assertTrue(session.startEditing())
        assertTrue(session.view.value.editing)
        // The list hears who holds it, without waiting for the socket.
        assertEquals("Ana", home.told.last().editing?.by?.displayName)
        // While the editor is open the hold is renewed.
        withContext(Dispatchers.Default) { withTimeout(5_000) { while (home.calls.count { it == "POST /editing" } < 3) kotlinx.coroutines.delay(10) } }

        assertTrue(session.save("Letter to Ben", "Dear Ben"))
        val view = session.view.value
        assertFalse(view.editing)
        assertEquals(2, view.document?.version)
        assertEquals("Dear Ben", view.document?.content)
        assertEquals("Letter to Ben", home.title)
        assertNull(home.told.last().editing)
        // Saved: nothing is renewed any more.
        val renewals = home.calls.count { it == "POST /editing" }
        withContext(Dispatchers.Default) { kotlinx.coroutines.delay(150) }
        assertEquals(renewals, home.calls.count { it == "POST /editing" })
    }

    @Test fun aHoldLostToSomeoneElseIsSaidAtOnceAndTheEditorStaysOpen() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session(renewMillis = 40)
        session.load()
        assertTrue(session.startEditing())
        // The hold ran out and someone else took the document.
        home.holder = ben
        withContext(Dispatchers.Default) { withTimeout(5_000) { while (session.view.value.notice == null) kotlinx.coroutines.delay(10) } }
        assertEquals(DocumentNotice.HoldLost, session.view.value.notice)
        assertTrue(session.view.value.editing)
        assertEquals("Ben", home.told.last().editing?.by?.displayName)
    }

    @Test fun aTitleLeftEmptyKeepsTheOneItHad() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        session.startEditing()
        assertTrue(session.save("   ", "Dear all"))
        assertEquals("Letter", home.title)
    }

    @Test fun whileSomeoneElseHoldsItNothingIsTaken() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        home.holder = ben
        val session = home.session()
        session.load()
        assertFalse(session.startEditing())
        val view = session.view.value
        assertFalse(view.editing)
        assertIs<DocumentRefusal.BeingEdited>(assertIs<DocumentNotice.Refused>(view.notice).why)
        // The refusal says who: the list knows it at once.
        assertEquals("Ben", home.told.last().editing?.by?.displayName)
    }

    @Test fun aSaveFromAnOlderVersionIsRefusedAndTheTextStaysInTheEditor() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        session.startEditing()
        // Maurice wrote in it meanwhile, at this member's request: a new version, the hold is over.
        home.version = 2; home.text = "Dear all"; home.holder = null
        session.follow(parsed(home.shaped(withText = false)))
        // The editor's text is the member's: the document is not read again under their hands.
        assertEquals(listOf("GET /", "POST /editing"), home.calls)

        assertFalse(session.save("Letter", "Dear Ben"))
        val refused = session.view.value
        assertTrue(refused.editing)
        assertFalse(refused.saving)
        assertIs<DocumentRefusal.Stale>(assertIs<DocumentNotice.Refused>(refused.notice).why)
        assertEquals("Dear all", home.text)

        // Cancelled: handed back, and read again as it stands.
        session.cancelEditing()
        val after = session.view.value
        assertFalse(after.editing)
        assertNull(after.notice)
        assertEquals(2, after.document?.version)
        assertEquals("Dear all", after.document?.content)
        assertEquals("DELETE /editing", home.calls[home.calls.size - 2])
    }

    @Test fun whatIsTypedIsSavedBeforeTheMessageGoesToMaurice() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        // Nothing being typed: nothing to save, the message goes.
        assertTrue(session.saveBeforeAsking("Letter", "ignored"))
        assertEquals(1, home.version)
        session.startEditing()
        assertTrue(session.saveBeforeAsking("Letter", "Dear Ben"))
        assertEquals("Dear Ben", home.text)
        assertFalse(session.view.value.editing)
        // Refused: the message does not go, so that Maurice does not write over what cannot be saved.
        session.startEditing()
        home.version = 7
        assertFalse(session.saveBeforeAsking("Letter", "Dear Cy"))
    }

    @Test fun theTextIsReadAgainWhenTheListSaysItMoved() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        // The same version (a hold taken or handed back): nothing to read.
        session.follow(parsed(home.shaped(withText = false)))
        assertEquals(listOf("GET /"), home.calls)
        home.version = 2; home.text = "Dear all"
        session.follow(parsed(home.shaped(withText = false)))
        withContext(Dispatchers.Default) { withTimeout(5_000) { session.view.first { it.document?.version == 2 } } }
        assertEquals("Dear all", session.view.value.document?.content)
    }

    @Test fun aDocumentTakenAwayIsSaidGone() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        home.deleted = true
        val opened = home.session()
        // A card of the thread opened a document that is no longer there.
        opened.load()
        assertTrue(opened.view.value.gone)
        assertNull(opened.view.value.loadError)
        assertEquals(listOf("doc_1"), home.gone)

        // Taken away by its author.
        val mine = Household(this@ConversationDocumentsTest)
        val session = mine.session()
        session.load()
        assertTrue(session.delete())
        assertTrue(session.view.value.gone)
        assertEquals(listOf("doc_1"), mine.gone)
    }

    @Test fun aCopyIsKeptInOnesNotesOrSaidNotTo() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        session.keep()
        assertEquals(DocumentNotice.Kept("Letter"), session.view.value.notice)
        assertFalse(session.view.value.busy)
        home.keepFails = true
        session.keep()
        assertEquals(DocumentNotice.KeepFailed, session.view.value.notice)
    }

    @Test fun closingThePanelHandsBackWhatWasHeld() = runTest {
        val home = Household(this@ConversationDocumentsTest)
        val session = home.session()
        session.load()
        session.startEditing()
        session.close()
        withContext(Dispatchers.Default) { withTimeout(5_000) { while ("DELETE /editing" !in home.calls) kotlinx.coroutines.delay(10) } }
        assertNull(home.holder)
    }

    // ── In the conversation ────────────────────────────────

    private suspend fun ChatController.settle() = withContext(Dispatchers.Default) {
        withTimeout(10_000) {
            combine(state, live) { s, l -> s to l }.first { (s, l) -> !s.turnRunning && l == null && !s.loadingMessages && s.messages.none { it.id.startsWith("local-") } }
        }
    }

    @Test fun aFirstDocumentShowsInAConversationJustCreated() = runTest {
        val card = """{"card":"document","action":"created","document":{"id":"doc_1","title":"Letter","version":1,"chars":4}}"""
        var detailReads = 0
        val http = client { request ->
            val path = request.url.encodedPath
            when {
                request.method == HttpMethod.Post && path == "/api/conversations" ->
                    respond("""{"id":"c1","created_at":"2026-12-15 08:00:00","updated_at":"2026-12-15 08:00:00"}""", HttpStatusCode.Created, json)
                request.method == HttpMethod.Post && path == "/api/conversations/c1/messages" -> respond(
                    listOf(
                        """{"type":"tool_call","tool":"write_document","status":"start"}""",
                        """{"type":"tool_data","tool":"write_document","data":$card}""",
                        """{"type":"tool_call","tool":"write_document","status":"end"}""",
                        """{"type":"text_delta","text":"Written."}""",
                        """{"type":"done","message_id":"m2"}""",
                    ).joinToString("\n"),
                    HttpStatusCode.OK, ndjson,
                )
                // The thread is read again when the turn is over; until then only the card has spoken.
                path == "/api/conversations/c1" -> {
                    detailReads++
                    respond(
                        """{"id":"c1","messages":[{"id":"m1","role":"user","content":"A letter","created_at":"x"},
                            {"id":"m2","role":"assistant","content":"Written.","data":[{"tool":"write_document","data":$card}],"created_at":"x"}],
                            "participants":[],"documents":[${doc()}]}""",
                        HttpStatusCode.OK, json,
                    )
                }
                path == "/api/conversations/c1/turn" -> respond("", HttpStatusCode.NoContent)
                path == "/api/conversations" -> respond("""[{"id":"c1","title":"A letter","updated_at":"x","created_at":"x"}]""", HttpStatusCode.OK, json)
                else -> respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
            }
        }
        val controller = ChatController(ChatApi(ApiClient("https://maison.test", "t", http)), scope, "u1", revealTimeoutMillis = 0)
        assertNull(controller.state.value.documents)
        controller.send("A letter")
        // From the card alone, before anything else is read: the conversation has a document.
        val early = withContext(Dispatchers.Default) { withTimeout(10_000) { controller.state.first { it.documents != null } } }
        assertEquals("Letter", early.documents!!.single().title)
        controller.settle()
        assertTrue(detailReads > 0)
        val state = controller.state.value
        // Read again with the thread: the document as the server shapes it, and its card on the reply.
        assertEquals("Ana", state.documents!!.single().createdBy?.displayName)
        assertEquals("doc_1", DocumentCard.of(state.messages.last().data!!.single().data)?.id)

        // Opened beside the thread; another conversation opened, it is closed.
        controller.showDocument("doc_1")
        assertEquals("doc_1", controller.state.value.shownDocumentId)
        assertEquals("c1", controller.documentSession("doc_1")?.conversationId)
        controller.startNew()
        assertNull(controller.state.value.shownDocumentId)
        assertNull(controller.state.value.documents)
        assertNull(controller.documentSession("doc_1"))
    }
}
