package eu.chezmaurice.core.model

import kotlinx.serialization.Serializable

/**
 * What the household's server read of an address — once, for everyone — for
 * the card under a message (`POST /api/v1/links/preview`). [image] is served
 * by the household (`/api/link-images/…`, open). A page that could not be
 * read has no title, and its host for [site].
 */
@Serializable
data class LinkCard(
    val url: String,
    val title: String = "",
    val site: String = "",
    val description: String = "",
    val image: String? = null,
) {
    companion object {
        /** A message carries four cards at most. */
        const val MAX = 4

        private val ADDRESS = Regex("""https?://[^\s<>"«»]+""", RegexOption.IGNORE_CASE)
        private val HOST = Regex("^[A-Za-z][A-Za-z0-9+.-]*://(?:[^/?#@\\s]*@)?([^/?#:\\s\\[\\]]+)")

        /** The card of an address not read yet: its site's name. */
        fun bare(url: String): LinkCard =
            LinkCard(url, site = HOST.find(url)?.groupValues?.get(1)?.removePrefix("www.") ?: url)

        /**
         * The web addresses written out in a text (http and https, as typed),
         * in order, each once, four at most. The punctuation that ends a
         * sentence, and a bracket closing one opened before the address, are
         * not part of it.
         */
        fun linksIn(text: String): List<String> {
            if (!text.contains("http", ignoreCase = true)) return emptyList()
            val found = mutableListOf<String>()
            for (match in ADDRESS.findAll(text)) {
                var literal = match.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '’', '…')
                while (literal.endsWith(')') && literal.count { it == ')' } > literal.count { it == '(' }) literal = literal.dropLast(1).trimEnd('.', ',', ';', ':', '!', '?')
                if (literal.substringAfter("://").isEmpty() || literal in found) continue
                found += literal
            }
            return found.take(MAX)
        }
    }
}
