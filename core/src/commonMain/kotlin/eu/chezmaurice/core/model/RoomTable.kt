package eu.chezmaurice.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Someone named in a room's line or on its table. */
@Serializable
data class RoomPerson(
    val id: String = "",
    @SerialName("display_name") val displayName: String = "",
    @SerialName("avatar_color") val avatarColor: String? = null,
)

/**
 * A line of a room's thread that is not a message — an item put on the table
 * or taken off, someone joining, leaving or taken out (server:
 * services/conversationEvents.ts). Absent from an older server.
 */
@Serializable
data class RoomLine(
    val id: String,
    /** table_added | table_removed | joined | left | removed. */
    val kind: String = "",
    val actor: RoomPerson? = null,
    val data: Payload = Payload(),
    /** The same UTC text as a message's: the lines sort among the messages by it. */
    @SerialName("created_at") val createdAt: String = "",
) {
    @Serializable
    data class Payload(
        val item: Item? = null,
        val member: RoomPerson? = null,
        @SerialName("added_by") val addedBy: RoomPerson? = null,
    )

    /** [id] comes as a string or a number (a book's is a number). */
    @Serializable
    data class Item(val type: String = "", val id: JsonPrimitive? = null, val title: String = "")

    val aboutTable: Boolean get() = kind.startsWith("table_")
}

/**
 * An item on a room's table: in front of everyone, read by Maurice whoever
 * speaks (server: services/composer/roomTable.ts).
 */
@Serializable
data class TableEntry(
    /** `<type>:<id>`. */
    val key: String,
    val item: Item = Item(),
    val title: String = "",
    @SerialName("added_by") val addedBy: RoomPerson = RoomPerson(),
    @SerialName("added_at") val addedAt: String = "",
) {
    @Serializable
    data class Item(val type: String = "", val id: JsonPrimitive? = null) {
        val rawId: String get() = id?.contentOrNull.orEmpty()
    }

    /** An article, which Carnet can keep a copy of: only `articles/<locale>/<slug>-fiche`. */
    val isArticle: Boolean get() = item.type == "fiche" && item.rawId.startsWith("articles/") && item.rawId.endsWith("-fiche")
}

/**
 * The lines that fall before message [index] and after the one before it; at
 * `messages.size`, those after the last message (`ChatView.eventsBefore`).
 * Each line has one place: before the first message dated at or after it. A
 * message not yet dated (the member's own, just sent) takes none.
 */
fun List<RoomLine>.before(index: Int, messages: List<Message>): List<RoomLine> {
    if (isEmpty()) return emptyList()
    return filter { line ->
        val slot = messages.indexOfFirst { it.createdAt.isNotBlank() && it.createdAt >= line.createdAt }
        (if (slot < 0) messages.size else slot) == index
    }
}
