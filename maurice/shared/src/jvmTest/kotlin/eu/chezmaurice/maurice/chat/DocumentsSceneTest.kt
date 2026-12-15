package eu.chezmaurice.maurice.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import eu.chezmaurice.core.chat.ChatApi
import eu.chezmaurice.core.chat.ChatController
import eu.chezmaurice.core.chat.ChatState
import eu.chezmaurice.core.chat.DocumentNotice
import eu.chezmaurice.core.chat.DocumentSession
import eu.chezmaurice.core.chat.DocumentView
import eu.chezmaurice.core.chat.DocumentsApi
import eu.chezmaurice.core.model.Conversation
import eu.chezmaurice.core.model.ConversationDocument
import eu.chezmaurice.core.model.DataBlock
import eu.chezmaurice.core.model.DocumentRefusal
import eu.chezmaurice.core.model.DocumentVersion
import eu.chezmaurice.core.model.Household
import eu.chezmaurice.core.model.Member
import eu.chezmaurice.core.model.Message
import eu.chezmaurice.core.model.Participant
import eu.chezmaurice.core.model.Role
import eu.chezmaurice.core.model.RoomLine
import eu.chezmaurice.core.model.RoomPerson
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.maurice.Frames
import eu.chezmaurice.maurice.Looks
import eu.chezmaurice.maurice.snapshot
import eu.chezmaurice.ui.LocalStrings
import eu.chezmaurice.ui.MauriceThemeProvider
import eu.chezmaurice.ui.Strings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A conversation's documents on screen, drawn by Compose's desktop engine:
 * the card a reply leaves, really tapped; the panel in each of its states,
 * beside the thread on a wide window and over it on a phone; and the words,
 * in every language the app speaks.
 */
class DocumentsSceneTest {
    private val nadia = RoomPerson("u2", "Nadia", "#a6452e")
    private val camille = RoomPerson("u1", "Camille", "#3d6b4f")

    private val letter = """
        # Lettre à la mairie

        Madame la Maire,

        Depuis les travaux de la rue des Tanneurs, **le stationnement résidentiel** n'est plus possible le soir pour les habitants du quartier.

        Nous vous demandons :

        1. le rétablissement des douze places supprimées ;
        2. une réunion avec les riverains avant la fin du mois.

        > Une pétition de soixante signatures est jointe à ce courrier.

        Veuillez agréer, Madame la Maire, nos salutations distinguées.
    """.trimIndent()

    private fun document(version: Int = 3, editing: RoomPerson? = null, text: String? = letter) = ConversationDocument(
        id = "doc_1", conversationId = "c1", title = "Lettre à la mairie", content = text, version = version, chars = letter.length,
        createdBy = nadia, updatedBy = nadia, updatedVia = "maurice", editing = editing?.let { ConversationDocument.Hold(it, "2026-12-15 10:02:00") },
    )

    private fun card(action: String = "created") =
        MauriceJson.parseToJsonElement("""{"card":"document","action":"$action","document":{"id":"doc_1","title":"Lettre à la mairie","version":3,"chars":612}}""")

    // ── The card under a reply ─────────────────────────────

    private fun tapCard(known: List<ConversationDocument>?): List<String> {
        val opened = mutableListOf<String>()
        ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            CompositionLocalProvider(LocalStrings provides Strings(emptyMap()), LocalThreadDocuments provides ThreadDocuments(known) { opened += it }) {
                MauriceThemeProvider("cream") { Box(Modifier.padding(10.dp)) { DocumentCardView(card()) } }
            }
        }.use { scene ->
            var t = 0L
            fun frame() { scene.render(t); t += 16_000_000L }
            frame()
            val at = Offset(200f, 40f)
            scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
            repeat(5) { frame() }
        }
        return opened
    }

    @Test fun theCardUnderAReplyOpensItsDocument() {
        assertEquals(listOf("doc_1"), tapCard(listOf(document(text = null))))
        // The household has not said which documents the conversation holds: the card still leads to it (the panel says if it is gone).
        assertEquals(listOf("doc_1"), tapCard(null))
    }

    @Test fun theCardOfADocumentTakenAwayOpensNothing() {
        assertEquals(emptyList(), tapCard(emptyList()))
        assertEquals(emptyList(), tapCard(listOf(document(text = null).copy(id = "doc_2"))))
    }

    // ── The panel ──────────────────────────────────────────

    private val api = DocumentsApi(ApiClient("https://maison.test", "t"))
    private fun panel(view: DocumentView, draft: String? = null) =
        DocumentPanelState(DocumentSession(api, "c1", "doc_1", CoroutineScope(Dispatchers.Default)).also { it.seed(view) }).also {
            if (draft != null) { it.draftTitle = "Lettre à la mairie"; it.draft = TextFieldValue(draft) }
        }

    @Composable
    private fun Panel(state: DocumentPanelState, listed: ConversationDocument?, me: String = "u2", onClose: () -> Unit = {}) {
        Surface(Modifier.fillMaxSize()) {
            DocumentPanel(state, listed = listed, listKnown = true, memberId = me, openedConversation = false, readOnly = false, serverUrl = "https://maison.test", onClose = onClose, modifier = Modifier.fillMaxSize())
        }
    }

    @Test fun thePanelClosesAtItsCross() {
        var closed = 0
        val state = panel(DocumentView(document = document()))
        ImageComposeScene(width = 480, height = 600, density = Density(1f)) {
            CompositionLocalProvider(LocalStrings provides Strings(emptyMap())) {
                MauriceThemeProvider("cream") { Panel(state, document(text = null)) { closed++ } }
            }
        }.use { scene ->
            var t = 0L
            fun frame() { scene.render(t); t += 16_000_000L }
            repeat(3) { frame() }
            // The cross ends the head of the panel, on the right.
            val at = Offset(480f - 10f - 18f, 28f)
            scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
            repeat(5) { frame() }
        }
        assertEquals(1, closed)
    }

    /** The ⋯ of the panel, really tapped: what can be done with the document, drawn (`build/screenshots/document-menu--<name>.png`). */
    private fun menu(name: String, me: String, listed: ConversationDocument): File {
        val state = panel(DocumentView(document = document()))
        val out = File("build/screenshots/document-menu--$name.png").also { it.parentFile.mkdirs() }
        val fr = Strings(table("fr"), table("en"))
        ImageComposeScene(width = 480, height = 700, density = Density(1f)) {
            CompositionLocalProvider(LocalStrings provides fr) { MauriceThemeProvider("cream") { Panel(state, listed, me = me) } }
        }.use { scene ->
            var t = 0L
            fun frame() = scene.render(t).also { t += 16_000_000L }
            repeat(3) { frame() }
            val at = Offset(480f - 10f - 36f - 10f - 18f, 30f)
            scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
            frame()
            scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
            var image = frame()
            repeat(30) { Thread.sleep(10); image = frame() }
            out.writeBytes(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        }
        return out
    }

    @Test fun thePanelsMenuOpens() {
        // Its author; then someone else, while Camille holds it.
        assertTrue(menu("author", "u2", document(text = null)).length() > 0)
        assertTrue(menu("other-held", "u3", document(text = null, editing = camille)).length() > 0)
    }

    @Test fun thePanelInEachOfItsStates() {
        val states = mapOf(
            "read" to (DocumentView(document = document()) to document(text = null)),
            // Camille is changing it by hand: said, and editing is not offered.
            "held" to (DocumentView(document = document()) to document(text = null, editing = camille)),
            "editing" to (DocumentView(document = document(editing = nadia), editing = true) to document(text = null, editing = nadia)),
            // Maurice wrote meanwhile: the save was refused, the text is still in the editor.
            "stale" to (DocumentView(document = document(editing = nadia), editing = true, notice = DocumentNotice.Refused(DocumentRefusal.Stale(null))) to document(version = 4, text = null)),
            "kept" to (DocumentView(document = document(), notice = DocumentNotice.Kept("Lettre à la mairie")) to document(text = null)),
            // Opened from a card whose document was taken away since.
            "gone" to (DocumentView(gone = true) to null),
            "unread" to (DocumentView(loadError = "[500] Request failed") to document(text = null)),
        )
        val shots = mutableListOf<File>()
        for ((name, state) in states) for (frame in listOf(Frames.phone, Frames.desktop.copy(name = "column", width = 480))) for (look in listOf(Looks.day, Looks.night, Looks.english)) {
            val (view, listed) = state
            shots += snapshot("document-$name", frame, look) { Panel(panel(view, draft = letter.takeIf { view.editing }), listed) }
        }
        assertTrue(shots.all { it.length() > 0 })
    }

    // ── In the conversation ────────────────────────────────

    private val household = Household(
        id = "h1", serverUrl = "https://maison.test", name = "Famille Martin", color = "#2c5aa0",
        members = listOf(
            Member("u1", "Camille", "#3d6b4f", hasPin = true, role = Role.Admin),
            Member("u2", "Nadia", "#a6452e", hasPin = true, role = Role.Standard),
        ),
        activeMemberId = "u2",
    )

    /** A household that hands the document over when its panel asks. */
    private fun controller(): ChatController {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val http = HttpClient(MockEngine { request ->
            if (request.url.encodedPath.endsWith("/documents/doc_1")) {
                respond("""{"document":${MauriceJson.encodeToString(ConversationDocument.serializer(), document())}}""", HttpStatusCode.OK, json)
            } else respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
        }) {
            expectSuccess = false
            install(ContentNegotiation) { json(MauriceJson) }
            install(HttpTimeout)
        }
        return ChatController(ChatApi(ApiClient("https://maison.test", "t", http)), CoroutineScope(Dispatchers.Default), "u2")
    }

    private val thread = listOf(
        Message("m1", role = "user", content = "Tu peux rédiger la lettre à la mairie pour le stationnement ?", authorId = "u2", createdAt = "2026-12-15 09:00:00"),
        Message(
            "m2", role = "assistant", content = "C'est rédigé : la lettre demande le rétablissement des places et une réunion avec les riverains.",
            data = listOf(DataBlock("write_document", card())), createdAt = "2026-12-15 09:01:00",
        ),
    )
    private val lines = listOf(
        RoomLine("e1", "document_edited", actor = camille, data = RoomLine.Payload(document = RoomLine.DocumentRef("doc_1", "Lettre à la mairie", 3)), createdAt = "2026-12-15 09:30:00"),
    )
    private val room = listOf(Participant("u2", role = "owner", displayName = "Nadia", avatarColor = "#a6452e"), Participant("u1", displayName = "Camille", avatarColor = "#3d6b4f"))

    @Test fun theDocumentStandsBesideTheThreadOrOverIt() {
        val base = ChatState(
            conversations = listOf(Conversation("c1", title = "Lettre à la mairie", updatedAt = "2026-12-15 09:01:00")),
            activeId = "c1", messages = thread, lines = lines, participants = room, documents = listOf(document(text = null)),
        )
        val shots = mutableListOf<File>()
        for ((name, state) in listOf("thread-with-document" to base, "document-open" to base.copy(shownDocumentId = "doc_1"))) {
            for (frame in listOf(Frames.phone, Frames.tablet, Frames.desktop)) for (look in listOf(Looks.day, Looks.night)) {
                shots += snapshot(name, frame, look) {
                    val controller = remember { controller().also { it.seed(state) } }
                    Surface(Modifier.fillMaxSize()) { HomeLayout(state, household, household.members[1], controller, true, {}, {}) }
                }
            }
        }
        assertTrue(shots.all { it.length() > 0 })
    }

    // ── The words ──────────────────────────────────────────

    private fun table(language: String): Map<String, String> = listOf("strings", "android")
        .map { File("src/commonMain/composeResources/files/$it/$language.strings") }
        .filter { it.exists() }.fold(emptyMap()) { all, file -> all + Strings.parse(file.readText()) }

    @Test fun everyLanguageHasTheDocumentsWords() {
        val english = table("en").filterKeys { it.startsWith("document.") || it.startsWith("event.document_") }
        assertEquals(37, english.size)
        fun holes(text: String) = Regex("%(@|ld)").findAll(text).map { it.value }.toList()
        for (language in listOf("fr", "de", "es", "it", "nl", "pt")) {
            val words = table(language)
            for ((key, en) in english) {
                val said = words[key]
                assertTrue(said != null, "$language has no $key")
                assertEquals(holes(en), holes(said), "$language $key")
            }
        }
        // French says « vous ».
        assertEquals("Gardé dans vos notes : « %@ »", table("fr")["document.kept"])
    }

    @Test fun aLineOfTheThreadAndThePanelSayWhoDidWhat() {
        val fr = Strings(table("fr"), table("en"))
        val words = { key: String, args: Array<Any?> -> fr(key, *args) }
        val edited = lines.single()
        assertEquals("Camille a modifié « Lettre à la mairie » à la main", roomLineText(edited, "u2", words))
        assertEquals("Vous avez modifié « Lettre à la mairie » à la main", roomLineText(edited, "u1", words))
        assertEquals("Vous avez ajouté le document « Lettre à la mairie »", roomLineText(edited.copy(kind = "document_added"), "u1", words))
        assertEquals("Camille a supprimé le document « Lettre à la mairie »", roomLineText(edited.copy(kind = "document_removed"), "u2", words))

        assertEquals("Version 3 · Maurice, pour Nadia", documentByline(document(), words))
        assertEquals("Version 4 · Camille", documentByline(document(version = 4).copy(updatedBy = camille, updatedVia = "member"), words))
        assertEquals("Version 3 · Maurice", documentByline(document().copy(updatedBy = null), words))
        assertEquals(
            "Maurice, pour Nadia · 2026-12-15 09:01",
            documentVersionAuthor(DocumentVersion(3, "Lettre à la mairie", 612, nadia, "maurice", "2026-12-15 09:01:44"), words),
        )
        assertEquals("Camille · 2026-12-15 09:30", documentVersionAuthor(DocumentVersion(4, author = camille, via = "member", createdAt = "2026-12-15T09:30:02"), words))

        assertEquals("Gardé dans vos notes : « Lettre à la mairie »", documentNoticeText(DocumentNotice.Kept("Lettre à la mairie"), words))
        assertEquals("Quelqu’un d’autre le modifie à la main en ce moment.", documentNoticeText(DocumentNotice.Refused(DocumentRefusal.BeingEdited(null)), words))
        assertTrue(documentNoticeText(DocumentNotice.Refused(DocumentRefusal.Stale(null)), words).startsWith("Le document a changé pendant que vous écriviez."))
        assertTrue(documentNoticeText(DocumentNotice.Refused(DocumentRefusal.AiConsent("Mistral")), words).startsWith("Vous n’avez pas accepté le fournisseur d’IA"))
        assertEquals("[500] Request failed", documentNoticeText(DocumentNotice.Refused(DocumentRefusal.Other("[500] Request failed")), words))
    }
}
