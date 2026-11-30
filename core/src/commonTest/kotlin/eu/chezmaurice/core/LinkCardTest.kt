package eu.chezmaurice.core

import eu.chezmaurice.core.composer.ComposerState
import eu.chezmaurice.core.model.LinkCard
import eu.chezmaurice.core.model.Message
import eu.chezmaurice.core.net.MauriceJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The card of an address in a message (30 November 2026). */
class LinkCardTest {
    @Test fun theAddressesWrittenInAText() {
        assertEquals(emptyList(), LinkCard.linksIn("no address here, not even www.example.org"))
        assertEquals(listOf("https://example.org/a"), LinkCard.linksIn("Lis ça : https://example.org/a."))
        assertEquals(
            listOf("https://example.org/a?b=1&c=2", "http://exemple.fr/x_(y)"),
            LinkCard.linksIn("(voir https://example.org/a?b=1&c=2) puis http://exemple.fr/x_(y), et encore https://example.org/a?b=1&c=2 !"),
        )
        // Four at most, in order.
        assertEquals(4, LinkCard.linksIn((1..6).joinToString(" ") { "https://example.org/$it" }).size)
        assertEquals(emptyList(), LinkCard.linksIn("https:// rien"))
    }

    @Test fun anAddressNotReadYetIsNamedByItsSite() {
        assertEquals(LinkCard("https://www.example.org/a/b", site = "example.org"), LinkCard.bare("https://www.example.org/a/b"))
    }

    @Test fun aMessageCarriesItsCardsAndAnOlderServerNone() {
        val m = MauriceJson.decodeFromString(Message.serializer(), """
            {"id":"m1","role":"user","content":"https://example.org/a","links":[
              {"url":"https://example.org/a","title":"A","site":"example.org","description":"","image":"/api/link-images/0123456789abcdef0123456789abcdef.jpg"}]}
        """)
        assertEquals("A", m.links?.single()?.title)
        assertNull(MauriceJson.decodeFromString(Message.serializer(), """{"id":"m1","role":"user","content":"x"}""").links)
    }

    @Test fun whatAMessageGoesWith() {
        val read = LinkCard("https://example.org/a", title = "A", site = "example.org")
        val state = ComposerState(linkCards = mapOf(read.url to read), dismissedLinks = setOf("https://example.org/b"))
        // Read ones as read, one taken back left out, a shared article after them, by its site's name.
        assertEquals(
            listOf(read, LinkCard.bare("https://autre.example/c")),
            state.cardsToSend("https://example.org/a et https://example.org/b", articles = listOf("https://autre.example/c")),
        )
    }

    @Test fun aHeldEntrySaysWhereAnArticleCameFrom() {
        val article = MauriceJson.decodeFromString(eu.chezmaurice.core.model.ConversationEntry.serializer(),
            """{"ref":"articles/fr/dune","collection":"articles","title":"Dune","image":null,"web_path":"/fr/articles/dune",
               "url":"https://example.org/dune","site":"Example","description":"Un désert."}""")
        assertEquals("https://example.org/dune", article.url)
        assertEquals("Example", article.site)
        // A book, or an older server: no page of origin.
        val book = MauriceJson.decodeFromString(eu.chezmaurice.core.model.ConversationEntry.serializer(), """{"ref":"books/fr/dune","collection":"books","title":"Dune"}""")
        assertNull(book.url)
        assertNull(book.description)
    }
}
