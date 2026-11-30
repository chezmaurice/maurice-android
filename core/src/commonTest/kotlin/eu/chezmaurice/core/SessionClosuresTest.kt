package eu.chezmaurice.core

import eu.chezmaurice.core.session.SessionClosures
import eu.chezmaurice.core.session.SessionClosures.Outcome
import eu.chezmaurice.core.store.MemoryKeyValueStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A session given up is closed on its server, at once or when it can next be reached (Carnet iOS `SessionClosures`). */
class SessionClosuresTest {
    private var clock = 1_000L
    private val store = MemoryKeyValueStore()
    private val sent = mutableListOf<String>()
    private var answer = Outcome.Closed
    private fun closures() = SessionClosures(store, "app.pending-logouts", { clock }) { sent += it.token; answer }

    @Test fun closedAtOnceWhenTheServerAnswers() = runTest {
        val closures = closures()
        closures.record("https://maison.test", "tok")
        closures.flush()
        assertEquals(listOf("tok"), sent)
        assertTrue(closures.pending.isEmpty())
    }

    @Test fun keptWhileOfflineThenReplayedAlsoAfterARestart() = runTest {
        answer = Outcome.Retry
        closures().apply { record("https://maison.test", "tok"); flush() }
        // Another launch reads the same store.
        val later = closures()
        assertEquals(listOf("tok"), later.pending.map { it.token })
        answer = Outcome.Closed
        later.flush()
        assertEquals(listOf("tok", "tok"), sent)
        assertTrue(later.pending.isEmpty())
    }

    @Test fun theSameSessionIsWrittenDownOnce() = runTest {
        val closures = closures()
        closures.record("https://maison.test", "tok")
        closures.record("https://maison.test", "tok")
        closures.record("", "tok")
        closures.record("https://maison.test", "")
        assertEquals(1, closures.pending.size)
    }

    @Test fun anEntryOlderThanTheSessionItselfIsDroppedUnsent() = runTest {
        answer = Outcome.Retry
        val closures = closures()
        closures.record("https://maison.test", "tok")
        clock += SessionClosures.LIFETIME_MILLIS + 1
        closures.flush()
        assertTrue(sent.isEmpty())
        assertTrue(closures.pending.isEmpty())
    }

    @Test fun onlyTheServersOwnYesOrA401EndsAnEntry() {
        assertEquals(Outcome.Closed, SessionClosures.outcome(200, """{"ok":true}"""))
        assertEquals(Outcome.Closed, SessionClosures.outcome(401, """{"error":"Unauthorized"}"""))
        // A captive portal answers 200 to anything.
        assertEquals(Outcome.Retry, SessionClosures.outcome(200, "<html>Sign in to the Wi-Fi</html>"))
        assertEquals(Outcome.Retry, SessionClosures.outcome(200, """{"ok":false}"""))
        assertEquals(Outcome.Retry, SessionClosures.outcome(502, ""))
    }
}
