package eu.chezmaurice.maurice.chat

import eu.chezmaurice.core.dictation.LiveDictation
import eu.chezmaurice.core.net.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The live dictation stream against the fake household's socket (`parity/server/fake-household.ts`), which counts what it hears. */
class LiveDictationStreamTest {
    private val port = System.getenv("PARITY_PORT") ?: "47800"
    private val scope = CoroutineScope(Dispatchers.Default)

    @Test fun `sound fed before the socket opens is heard, in order, and the last text ends the stream`() = runBlocking {
        val heard = CopyOnWriteArrayList<String>()
        val live = LiveDictation(ApiClient("http://127.0.0.1:$port", "t"), scope) { heard += it }
        // From the first tenth of a second: the socket is still opening.
        repeat(3) { live.feed(ByteArray(3200)) }
        assertEquals("9600 bytes.", live.finish())
        assertEquals(listOf("3200 bytes", "6400 bytes", "9600 bytes"), heard.toList())
    }

    @Test fun `a household that refuses the stream gives no text`() = runBlocking {
        val live = LiveDictation(ApiClient("http://127.0.0.1:$port", "someone-else"), scope) {}
        live.feed(ByteArray(3200))
        assertNull(live.finish())
    }

    @Test fun `more sound than the stream can hold is given up, not sent with a hole in it`() = runBlocking {
        val live = LiveDictation(ApiClient("http://127.0.0.1:1", "t"), scope) {}
        repeat(200) { live.feed(ByteArray(3200)) }
        assertNull(live.finish())
    }
}
