package eu.chezmaurice.core.model

import eu.chezmaurice.core.net.ApiError
import eu.chezmaurice.core.net.MauriceJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * A document written beside a conversation (server:
 * services/conversationDocuments.ts): Markdown that Maurice writes and revises
 * turn by turn, and that the people in the conversation may change by hand,
 * one at a time. [content] is absent from the lists (the conversation's
 * detail, the socket) and present when the document itself is read.
 */
@Serializable
data class ConversationDocument(
    val id: String,
    @SerialName("conversation_id") val conversationId: String = "",
    val title: String = "",
    val content: String? = null,
    val version: Int = 0,
    val chars: Int = 0,
    @SerialName("created_by") val createdBy: RoomPerson? = null,
    @SerialName("created_at") val createdAt: String = "",
    /** Who changed it last by hand, or at whose request Maurice did. */
    @SerialName("updated_by") val updatedBy: RoomPerson? = null,
    /** "maurice" | "member". */
    @SerialName("updated_via") val updatedVia: String? = null,
    @SerialName("updated_at") val updatedAt: String = "",
    /** Who is changing it by hand right now, if anyone. */
    val editing: Hold? = null,
) {
    /**
     * [until] is the server's clock, never compared with this device's: a hold
     * lasts until the socket says otherwise.
     */
    @Serializable
    data class Hold(val by: RoomPerson = RoomPerson(), val until: String = "")

    val byMaurice: Boolean get() = updatedVia == "maurice"

    /** Whoever holds it for changing by hand, unless that is [memberId]. */
    fun heldByOther(memberId: String): RoomPerson? = editing?.by?.takeIf { it.id != memberId }
}

/** A past state of a document, without its text. */
@Serializable
data class DocumentVersion(
    val version: Int,
    val title: String = "",
    val chars: Int = 0,
    val author: RoomPerson? = null,
    /** "maurice" | "member". */
    val via: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

/** A past state of a document, with its text. */
@Serializable
data class DocumentVersionText(val version: Int, val title: String = "", val content: String = "")

/** The copy of a document kept in the member's own notes. */
@Serializable
data class KeptNote(val id: String = "", val locale: String = "", val title: String = "")

// ── The conversation's list, as it hears of changes ─────────────
//
// Null is a household that knows nothing of documents; a list, even empty,
// one that does.

/**
 * The socket said a document was written or changed, taken for editing or
 * handed back: it takes its place in the list, a new one at the end. A word
 * about a state older than the one known is dropped (versions only grow).
 */
fun List<ConversationDocument>?.told(document: ConversationDocument): List<ConversationDocument> {
    val all = orEmpty()
    val known = all.firstOrNull { it.id == document.id } ?: return all + document
    if (document.version < known.version) return all
    return all.map { if (it.id == document.id) document else it }
}

/** The socket said a document was taken away. */
fun List<ConversationDocument>?.without(id: String): List<ConversationDocument>? = this?.filterNot { it.id == id }

/**
 * Maurice wrote in a document during the turn being read (a `tool_data` whose
 * card is "document"): the list follows at once, even where the socket has not
 * said so yet — a conversation just created. Only what the card says is taken;
 * a card about a state already known changes nothing.
 */
fun List<ConversationDocument>?.written(card: JsonElement): List<ConversationDocument>? {
    val seen = DocumentCard.of(card) ?: return this
    val all = orEmpty()
    val known = all.firstOrNull { it.id == seen.id }
        ?: return all + ConversationDocument(id = seen.id, title = seen.title, version = seen.version, chars = seen.chars, updatedVia = "maurice")
    if (known.version >= seen.version) return all
    // Maurice wrote: whoever asked no longer holds it, if they did.
    return all.map {
        if (it.id == seen.id) it.copy(title = seen.title, version = seen.version, chars = seen.chars, updatedVia = "maurice", editing = null) else it
    }
}

/**
 * What a reply leaves when Maurice wrote in a document
 * (`{ card: "document", action, document: { id, title, version, chars } }`).
 */
data class DocumentCard(val id: String, val title: String, val version: Int, val chars: Int, val action: String) {
    companion object {
        fun of(data: JsonElement): DocumentCard? {
            val card = data as? JsonObject ?: return null
            if ((card["card"] as? JsonPrimitive)?.content != "document") return null
            val document = card["document"] as? JsonObject ?: return null
            val id = (document["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() } ?: return null
            return DocumentCard(
                id = id,
                title = (document["title"] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty(),
                version = (document["version"] as? JsonPrimitive)?.intOrNull ?: 0,
                chars = (document["chars"] as? JsonPrimitive)?.intOrNull ?: 0,
                action = (card["action"] as? JsonPrimitive)?.content.orEmpty(),
            )
        }
    }
}

// ── What the server refuses ─────────────────────────────────────

/** Why a document could not be read or changed, as the app is to say it. */
sealed interface DocumentRefusal {
    /** 423: someone else is changing it by hand. [document] says who. */
    data class BeingEdited(val document: ConversationDocument?) : DocumentRefusal
    /** 409: it moved since the version the change started from. [document] is how it reads now. */
    data class Stale(val document: ConversationDocument?) : DocumentRefusal
    /** 403: the member has not agreed to the provider this conversation's turns run on. */
    data class AiConsent(val provider: String) : DocumentRefusal
    /** 403: not theirs to take away, or a conversation nothing is written in. */
    data object Forbidden : DocumentRefusal

    /** The conversation can only be read. */
    data object ReadOnly : DocumentRefusal
    /** 413. */
    data object TooLong : DocumentRefusal
    /** 409: the conversation holds as many as it may. */
    data object TooMany : DocumentRefusal
    /** 404: it was taken away (or the conversation was). */
    data object Gone : DocumentRefusal
    /** Anything else, in the words the app shows of any failure. */
    data class Other(val message: String) : DocumentRefusal

    companion object {
        fun of(error: Throwable): DocumentRefusal {
            val e = error as? ApiError ?: return Other(error.message ?: "")
            fun document() = e.body?.get("document")?.let {
                runCatching { MauriceJson.decodeFromJsonElement(ConversationDocument.serializer(), it) }.getOrNull()
            }
            return when {
                e.status == 423 -> BeingEdited(document())
                e.status == 409 && e.message == "stale" -> Stale(document())
                e.status == 409 && e.message == "too_many" -> TooMany
                e.status == 403 && e.message == "ai_consent" ->
                    AiConsent(((e.body?.get("provider") as? JsonObject)?.get("name") as? JsonPrimitive)?.content.orEmpty())
                e.status == 403 && e.message == "read_only" -> ReadOnly
                e.status == 403 -> Forbidden
                e.status == 413 -> TooLong
                // An older household answers `unknown_route`: not a document taken away.
                e.status == 404 && !e.isUnknownRoute -> Gone
                else -> Other(e.shown)
            }
        }
    }
}

/**
 * The name of an exported file, as the server names it (documentExport.ts,
 * `fileName`): letters and digits in any alphabet, the rest as dashes.
 */
fun documentFileName(title: String, format: String): String {
    val base = title.replace(Regex("""[^\p{L}\p{N}]+"""), "-").trim('-').take(80).ifEmpty { "document" }
    return "$base.$format"
}
