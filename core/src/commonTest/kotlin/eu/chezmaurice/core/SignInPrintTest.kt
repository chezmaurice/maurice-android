package eu.chezmaurice.core

import eu.chezmaurice.core.session.Session
import eu.chezmaurice.core.store.MemoryKeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

/** The print of the sign-in in what the app last told the server of its device: a new session tells again. */
class SignInPrintTest {
    private val session = Session(MemoryKeyValueStore(), "maurice")

    @Test fun aNewSessionChangesThePrintAndTheSameOneKeepsIt() {
        val first = session.signInPrint("maus_first-session-token")
        assertEquals(first, session.signInPrint("maus_first-session-token"))
        assertNotEquals(first, session.signInPrint("maus_second-session-token"))
        assertEquals(8, first.length)
        assertFalse("first-session" in first)
    }
}
