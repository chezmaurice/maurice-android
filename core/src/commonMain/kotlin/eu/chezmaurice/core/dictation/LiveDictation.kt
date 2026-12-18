package eu.chezmaurice.core.dictation

import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.MauriceJson
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The household's live transcription — `/api/dictation/live`, a socket
 * (`LiveDictationSession` on iOS). The server says `ready`; the app sends the
 * microphone as it comes, 16 kHz mono 16-bit PCM in binary frames; the server
 * answers `text` events, each the whole text heard so far; `end` asks for the
 * last one, `done`.
 *
 * What it writes is a preview: the whole recording is heard once more at the
 * stop (`DictationApi.transcribe`) and that text is the one that stays.
 */
class LiveDictation(private val api: ApiClient, scope: CoroutineScope, private val onText: (String) -> Unit) {
    // About sixteen seconds of sound waiting for the network — the socket still opening, or a slow
    // link; past it the stream is given up.
    private val chunks = Channel<ByteArray>(160)
    @kotlin.concurrent.Volatile private var overflowed = false

    /** The stream from its opening to its last text; null when it failed on the way. */
    private val run: Deferred<String?> = scope.async {
        try { stream() } catch (e: CancellationException) { throw e } catch (_: Throwable) { null }
    }

    /** From the audio thread, also before the socket is open: never waits. */
    fun feed(pcm: ByteArray) {
        if (overflowed) return
        if (chunks.trySend(pcm).isFailure) { overflowed = true; chunks.close() }
    }

    /** No more sound: the last text of the stream, or null when it failed or took too long. */
    suspend fun finish(): String? {
        chunks.close()
        return try { withTimeoutOrNull(WAIT) { run.await() } } finally { cancel() }
    }

    fun cancel() {
        chunks.close()
        run.cancel()
    }

    private suspend fun stream(): String? {
        val socket = withTimeoutOrNull(WAIT) {
            api.http.webSocketSession(socketUrl(api.baseUrl)) {
                header(HttpHeaders.Authorization, "Bearer ${api.token.orEmpty()}")
                timeout { requestTimeoutMillis = Long.MAX_VALUE }
            }
        } ?: return null
        try {
            val ready = withTimeoutOrNull(WAIT) {
                var first: Frame
                do { first = socket.incoming.receive() } while (first !is Frame.Text)
                event((first as Frame.Text).readText())?.first == "ready"
            } ?: false
            if (!ready) return null
            return coroutineScope {
                val sender = launch {
                    try {
                        for (chunk in chunks) socket.send(Frame.Binary(true, chunk))
                        // Sound was dropped on the way: what the stream heard has a hole in it.
                        if (overflowed) socket.close() else socket.send(Frame.Text("end"))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        runCatching { socket.close() }
                    }
                }
                var last: String? = null
                for (frame in socket.incoming) {
                    if (frame !is Frame.Text) continue
                    val (type, text) = event(frame.readText()) ?: continue
                    if (type == "done") { last = text; break }
                    if (type == "error") break
                    if (type == "text") text?.let(onText)
                }
                sender.cancel()
                last
            }
        } finally {
            withContext(NonCancellable) { runCatching { socket.close() } }
        }
    }

    companion object {
        private const val WAIT = 15_000L

        /** `type` and `text` of an event, or null for anything else. */
        internal fun event(text: String): Pair<String, String?>? = runCatching {
            val o = MauriceJson.parseToJsonElement(text) as? JsonObject ?: return null
            val type = (o["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            type to (o["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        }.getOrNull()

        internal fun socketUrl(baseUrl: String): String =
            baseUrl.trimEnd('/').replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/dictation/live"
    }
}

/** 16 kHz mono 16-bit PCM as a WAV file (`audio/wav`), which the server takes as is. */
fun pcm16kWav(pcm: ByteArray): ByteArray {
    val out = ByteArray(44 + pcm.size)
    fun ascii(at: Int, s: String) { for (i in s.indices) out[at + i] = s[i].code.toByte() }
    fun int(at: Int, v: Int) { for (i in 0 until 4) out[at + i] = (v shr (8 * i)).toByte() }
    fun short(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte() }
    ascii(0, "RIFF"); int(4, 36 + pcm.size); ascii(8, "WAVE")
    ascii(12, "fmt "); int(16, 16); short(20, 1); short(22, 1)
    int(24, 16_000); int(28, 32_000); short(32, 2); short(34, 16)
    ascii(36, "data"); int(40, pcm.size)
    pcm.copyInto(out, 44)
    return out
}
