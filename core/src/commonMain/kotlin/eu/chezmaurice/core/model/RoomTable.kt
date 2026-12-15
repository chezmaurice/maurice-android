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
    /** table_added | table_removed | joined | left | removed | document_added | document_edited | document_removed. */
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
        /** What a person did by hand to a document of the conversation. */
        val document: DocumentRef? = null,
    )

    @Serializable
    data class DocumentRef(val id: String = "", val title: String = "", val version: Int? = null)

    /** [id] comes as a string or a number (a book's is a number). */
    @Serializable
    data class Item(
        val type: String = "", val id: JsonPrimitive? = null, val title: String = "",
        /** Set when the item is an entry of Carnet (a book, an article, a film…): the thread shows it as a card. */
        val collection: String? = null,
        /** Its cover: a path any member of the household can read, or an address. */
        val image: String? = null,
    ) {
        /** The item's key on the table: `<type>:<id>`. */
        val key: String get() = "$type:${id?.contentOrNull.orEmpty()}"
    }

    /** An entry of Carnet put on the table: a card, not a line. */
    val entryCard: Item? get() = data.item?.takeIf { kind == "table_added" && it.collection != null }

    val aboutTable: Boolean get() = kind.startsWith("table_")

    /** The document a line is about, when it can still be opened from it (not once taken away). */
    val documentToOpen: String? get() =
        data.document?.id?.takeIf { it.isNotEmpty() && (kind == "document_added" || kind == "document_edited") }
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
    /** The entry of Carnet this item is, when it is one: it can be opened, or added to one's own Carnet. */
    val entry: Entry? = null,
) {
    @Serializable
    data class Entry(val collection: String = "", val locale: String = "", val slug: String = "", val image: String? = null)

    @Serializable
    data class Item(val type: String = "", val id: JsonPrimitive? = null) {
        val rawId: String get() = id?.contentOrNull.orEmpty()
    }
}

/**
 * The lines that fall before message [index] and after the one before it; at
 * `messages.size`, those after the last message (`ChatView.eventsBefore`).
 * Each line has one place: before the first message dated at or after it. A
 * message not yet dated (the member's own, just sent) takes none.
 */
/** Where an entry of the table is in the member's own Carnet: `<collection>/<locale>/<slug>`, and its page in their garden. */
@Serializable
data class CarnetPlace(val ref: String = "", @SerialName("web_path") val webPath: String? = null)

/** `GET …/table/:key/carnet`: whether the member has the entry, and whether they may add it. */
@Serializable
data class CarnetState(@SerialName("in_carnet") val inCarnet: CarnetPlace? = null, @SerialName("can_add") val canAdd: Boolean = false)

fun List<RoomLine>.before(index: Int, messages: List<Message>): List<RoomLine> {
    if (isEmpty()) return emptyList()
    return filter { line ->
        val slot = messages.indexOfFirst { it.createdAt.isNotBlank() && it.createdAt >= line.createdAt }
        (if (slot < 0) messages.size else slot) == index
    }
}
