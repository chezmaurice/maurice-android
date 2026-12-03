package eu.chezmaurice.core.session

import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.store.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Sessions this device gave up — a member signed out, a household was
 * forgotten — that the household's server has not yet been told to close
 * (`SessionClosures.swift`).
 *
 * Erasing a token here does not end the session there: until the server is
 * told (`POST /api/auth/logout`, which closes the session of the token it is
 * sent with), whoever holds a copy of the token is still signed in. So a
 * session given up is written down first, then closed; if the server cannot
 * be reached it stays written down, and is closed when the app next comes to
 * the front with the network back ([flush]).
 *
 * The list is kept as the tokens are (the store's secrets): an entry is a
 * token until the server has closed it.
 */
class SessionClosures(
    private val store: KeyValueStore,
    private val key: String,
    private val now: () -> Long,
    private val send: suspend (Pending) -> Outcome,
) {
    @Serializable
    data class Pending(
        val server: String,
        val token: String,
        /** Milliseconds. */ val since: Long,
        /** This device's push address, to take off the member's list before the session closes; null when it has none. */
        val push: String? = null,
    )

    /** What the server answered to a closure. */
    enum class Outcome {
        /** Closed now (the server's own `{"ok": true}`), or already closed or unknown there (401). */
        Closed,
        /** No answer, or an answer that says nothing about the session: ask again. */
        Retry,
    }

    private val flushing = Mutex()

    val pending: List<Pending> get() = load()

    /** Give a session up: written down before this returns — the caller erases the token next. */
    fun record(server: String, token: String, push: String? = null) {
        if (server.isEmpty() || token.isEmpty()) return
        val list = load()
        if (list.any { it.server == server && it.token == token }) return
        save(list + Pending(server, token, now(), push?.ifEmpty { null }))
    }

    /**
     * Close on their servers the sessions still written down. One pass at a
     * time; a session that could not be closed stays for the next pass.
     */
    suspend fun flush() {
        if (!flushing.tryLock()) return
        try {
            val done = mutableListOf<Pending>()
            for (entry in load()) {
                if (now() - entry.since > LIFETIME_MILLIS || send(entry) == Outcome.Closed) done += entry
            }
            // Read again: a session may have been given up during the pass.
            if (done.isNotEmpty()) save(load() - done.toSet())
        } finally {
            flushing.unlock()
        }
    }

    private fun load(): List<Pending> = store.getSecret(key)?.let {
        runCatching { MauriceJson.decodeFromString(ListSerializer(Pending.serializer()), it) }.getOrNull()
    }.orEmpty()

    private fun save(list: List<Pending>) =
        store.putSecret(key, if (list.isEmpty()) null else MauriceJson.encodeToString(ListSerializer(Pending.serializer()), list))

    companion object {
        /**
         * A session nobody uses ends on the server by itself after this long;
         * an entry older than that has nothing left to close.
         */
        const val LIFETIME_MILLIS = 90L * 24 * 3600 * 1000

        /**
         * `POST /api/auth/logout` with the session's own token. Not through
         * `ApiClient`: a 401 here is the expected answer for a session
         * already closed, not a session to report as refused.
         */
        suspend fun post(http: HttpClient, entry: Pending): Outcome = try {
            // The push address first: once the session is closed, nothing may take it off.
            if (entry.push != null) {
                val unregistered = http.delete(entry.server.trimEnd('/') + "/api/users/me/device-token/" + encodeQueryValue(entry.push)) {
                    bearerAuth(entry.token)
                    timeout { requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
                }
                if (unregisterOutcome(unregistered.status.value) == Outcome.Retry) return Outcome.Retry
            }
            val response = http.post(entry.server.trimEnd('/') + "/api/auth/logout") {
                bearerAuth(entry.token)
                timeout { requestTimeoutMillis = 15_000; socketTimeoutMillis = 15_000 }
                setBody(TextContent("{}", ContentType.Application.Json))
            }
            outcome(response.status.value, response.bodyAsText())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Outcome.Retry
        }

        /**
         * The push address taken off: done, or nothing left to take off (404),
         * or a session already closed (401, whose push list the server
         * dropped with it). A server error or a refusal to wait: again.
         */
        fun unregisterOutcome(status: Int): Outcome =
            if (status in 200..299 || status == 401 || status == 404) Outcome.Closed else Outcome.Retry

        /**
         * A success counts only when it is the server's own (`{"ok": true}`):
         * on a household reached over plain http, a captive portal answers 200
         * to anything, and the session would be forgotten without being closed.
         */
        fun outcome(status: Int, body: String): Outcome {
            if (status == 401) return Outcome.Closed
            if (status !in 200..299) return Outcome.Retry
            val ok = runCatching { MauriceJson.parseToJsonElement(body).jsonObject["ok"]?.jsonPrimitive?.booleanOrNull }.getOrNull()
            return if (ok == true) Outcome.Closed else Outcome.Retry
        }
    }
}
