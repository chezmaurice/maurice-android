package eu.chezmaurice.core.chat

/**
 * `@maurice` in a room's message: what calls Maurice there (20 December
 * 2026). A room has one send button; what is sent goes to its people, and to
 * Maurice too when the message names him. The rule is the server's own
 * (`SUMMON_RE` in `routes/conversations.ts`): `@maurice` or `@claude`, any
 * case, not glued to a word before it (an e-mail address) nor to one after.
 */
object MauriceMention {
    private val MENTION = Regex("(?<![A-Za-z0-9_])@(claude|maurice)(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
    private const val NAME = "@maurice"

    /** True when [text] calls Maurice. */
    fun summons(text: String): Boolean = MENTION.containsMatchIn(text)

    /** Where the mentions stand in [text], to draw them in another colour. */
    fun ranges(text: String): List<IntRange> = MENTION.findAll(text).map { it.range }.toList()

    /**
     * The `@`, `@m`, `@mau`… being typed just before [caret], which `@maurice`
     * would complete: its range, or null. A whole `@maurice` is not offered again.
     */
    fun typing(text: String, caret: Int): IntRange? {
        if (caret !in 1..text.length) return null
        val at = text.lastIndexOf('@', caret - 1)
        if (at < 0 || (at > 0 && (text[at - 1].isLetterOrDigit() || text[at - 1] == '_'))) return null
        val typed = text.substring(at, caret)
        if (typed.length >= NAME.length || !NAME.startsWith(typed, ignoreCase = true)) return null
        if (caret < text.length && (text[caret].isLetterOrDigit() || text[caret] == '_')) return null
        return at until caret
    }

    /** [text] with `@maurice` in place of [range], and where the caret stands after it. */
    fun complete(text: String, range: IntRange): Pair<String, Int> {
        val after = text.substring(range.last + 1)
        val insert = if (after.startsWith(" ")) NAME else "$NAME "
        return (text.substring(0, range.first) + insert + after) to (range.first + insert.length + if (after.startsWith(" ")) 1 else 0)
    }
}
