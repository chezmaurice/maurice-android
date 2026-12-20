package eu.chezmaurice.core

import eu.chezmaurice.core.chat.MauriceMention
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `@maurice` calls Maurice in a room, by the server's own rule. */
class MauriceMentionTest {
    @Test fun theMentionCallsMauriceInAnyCase() {
        for (text in listOf("@maurice what do you think?", "And you, @Maurice?", "@MAURICE", "ask (@claude) then", "line\n@maurice"))
            assertTrue(MauriceMention.summons(text), text)
    }

    @Test fun whatOnlyLooksLikeItDoesNot() {
        for (text in listOf("Maurice, what do you think?", "write to paul@maurice.example", "@mauricette is here", "@maurice_bot", "x_@maurice", "@ maurice"))
            assertFalse(MauriceMention.summons(text), text)
    }

    @Test fun theMentionsAreFound() {
        assertEquals(listOf(0..7, 13..20), MauriceMention.ranges("@maurice and @Maurice, not a@maurice"))
    }

    @Test fun aMentionBeingTypedIsCompleted() {
        assertEquals(6..6, MauriceMention.typing("Hello @", 7))
        assertEquals(6..9, MauriceMention.typing("Hello @Mau", 10))
        assertNull(MauriceMention.typing("Hello @maurice", 14), "already whole")
        assertNull(MauriceMention.typing("Hello @marc", 11))
        assertNull(MauriceMention.typing("paul@m", 6), "an address")
        assertNull(MauriceMention.typing("Hello", 5))
        assertEquals("Hello @maurice " to 15, MauriceMention.complete("Hello @ma", 6..8))
        assertEquals("@maurice you there" to 9, MauriceMention.complete("@ you there", 0..0))
    }
}
