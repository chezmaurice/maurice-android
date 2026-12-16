package eu.chezmaurice.core

import eu.chezmaurice.core.chat.ChatApi
import eu.chezmaurice.core.chat.ChatController
import eu.chezmaurice.core.chat.UserEvent
import eu.chezmaurice.core.chat.parseUserEvent
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.MauriceJson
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/** The list of conversations follows what another device did (`conversations_changed`). */
class ConversationListFollowsTest {
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))

    /** A household whose list is [titles], by id; it counts how often the list is read. */
    private inner class Household(var titles: LinkedHashMap<String, String>) {
        var listReads = 0
        private val http = HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path == "/api/conversations" -> {
                    listReads++
                    val limit = request.url.parameters["limit"]?.toInt() ?: 40
                    val after = request.url.parameters["before_id"]
                    val rows = titles.entries.toList().let { all -> if (after == null) all else all.drop(all.indexOfFirst { it.key == after } + 1) }
                    respond(rows.take(limit).joinToString(",", "[", "]") { """{"id":"${it.key}","title":"${it.value}","updated_at":"x","created_at":"x"}""" }, HttpStatusCode.OK, json)
                }
                path.startsWith("/api/conversations/") -> respond("""{"id":"${path.substringAfterLast('/')}","messages":[],"participants":[]}""", HttpStatusCode.OK, json)
                else -> respond("""{"error":"Not found"}""", HttpStatusCode.NotFound, json)
            }
        }) {
            expectSuccess = false
            install(ContentNegotiation) { json(MauriceJson) }
            install(HttpTimeout)
        }
        val controller = ChatController(ChatApi(ApiClient("https://maison.test", "t", http)), scope, "u1", listReloadMillis = 60)
        suspend fun until(what: (List<String>) -> Boolean) = withContext(Dispatchers.Default) {
            withTimeout(10_000) { controller.state.first { s -> what(s.conversations.map { it.title.orEmpty() }) } }
        }
    }

    @Test fun theSocketSaysWhatChanged() = assertEquals(
        UserEvent.ListChanged("c7", "renamed"),
        parseUserEvent("""{"type":"conversations_changed","conversationId":"c7","change":"renamed"}"""),
    )

    @Test fun oneStartedOrNamedElsewhereShowsAfterOneReadForABurst() = runTest {
        val home = Household(linkedMapOf("c1" to "Letter"))
        home.controller.loadConversations().join()
        val before = home.listReads

        home.titles = linkedMapOf("c2" to "Holidays", "c1" to "Letter to the town hall")
        home.controller.onUserEvent(UserEvent.ListChanged("c2", "created"))
        home.controller.onUserEvent(UserEvent.ListChanged("c2", "renamed"))
        home.controller.onUserEvent(UserEvent.ListChanged("c1", "renamed"))
        home.until { it == listOf("Holidays", "Letter to the town hall") }
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals(before + 1, home.listReads)
    }

    @Test fun theOlderOnesAlreadyPagedInStay() = runTest {
        val all = LinkedHashMap<String, String>().apply { for (i in 1..50) put("c$i", "Talk $i") }
        val home = Household(all)
        home.controller.loadConversations().join()
        // What a scroll paged in beyond the first forty.
        home.controller.loadMore()
        home.until { it.size == 50 }

        home.titles = LinkedHashMap<String, String>().apply { put("c0", "New"); putAll(all) }
        val known = home.controller.state.value.conversations.size
        home.controller.onUserEvent(UserEvent.ListChanged("c0", "created"))
        val titles = home.until { it.firstOrNull() == "New" }.conversations.map { it.id }
        assertEquals(titles.distinct(), titles)
        assertEquals(known + 1, titles.size)
    }

    @Test fun oneDeletedOrLeftElsewhereGoesAndTheFirstLeftOpens() = runTest {
        val home = Household(linkedMapOf("c1" to "Letter", "c2" to "Holidays", "c3" to "Room"))
        home.controller.loadConversations().join()
        home.controller.open("c1")
        val before = home.listReads

        home.controller.onUserEvent(UserEvent.ListChanged("c3", "left"))
        home.until { it == listOf("Letter", "Holidays") }
        assertEquals("c1", home.controller.state.value.activeId)

        // The one on screen: the first left in the list takes its place.
        home.controller.onUserEvent(UserEvent.ListChanged("c1", "deleted"))
        home.until { it == listOf("Holidays") }
        withContext(Dispatchers.Default) { withTimeout(10_000) { home.controller.state.first { it.activeId == "c2" } } }
        // One this device does not list is no news.
        home.controller.onUserEvent(UserEvent.ListChanged("c9", "deleted"))
        assertEquals(before, home.listReads)
    }
}
