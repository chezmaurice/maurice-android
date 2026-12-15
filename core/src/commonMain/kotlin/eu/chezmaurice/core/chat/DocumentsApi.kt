package eu.chezmaurice.core.chat

import eu.chezmaurice.core.model.ConversationDocument
import eu.chezmaurice.core.model.DocumentVersion
import eu.chezmaurice.core.model.DocumentVersionText
import eu.chezmaurice.core.model.KeptNote
import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.toApiError
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable private data class DocumentAnswer(val document: ConversationDocument)
@Serializable private data class DocumentsAnswer(val documents: List<ConversationDocument> = emptyList())
@Serializable private data class VersionsAnswer(val versions: List<DocumentVersion> = emptyList())
@Serializable private data class KeptAnswer(val note: KeptNote = KeptNote())

/**
 * A conversation's documents, `/api/conversations/:id/documents…` (server:
 * routes/conversationDocuments.ts). Every refusal is an `ApiError`;
 * `DocumentRefusal.of` says which.
 */
class DocumentsApi(private val api: ApiClient) {
    private fun path(conversationId: String, documentId: String? = null) =
        "/api/conversations/${conversationId.encodeURLPathPart()}/documents" + documentId?.let { "/" + it.encodeURLPathPart() }.orEmpty()

    /** The conversation's documents, oldest first, with their text. */
    suspend fun list(conversationId: String): List<ConversationDocument> =
        api.get<DocumentsAnswer>(path(conversationId)).documents

    /** One written by hand, or pasted in. */
    suspend fun create(conversationId: String, title: String, content: String = ""): ConversationDocument =
        api.post<DocumentAnswer>(path(conversationId), buildJsonObject { put("title", title); put("content", content) }).document

    /** The document with its text. */
    suspend fun get(conversationId: String, id: String): ConversationDocument =
        api.get<DocumentAnswer>(path(conversationId, id)).document

    /**
     * A change by hand, from the version it started from. What is left null
     * stays as it is: a title alone renames, and needs no hold when nobody
     * holds the document. A save hands the document back.
     */
    suspend fun save(conversationId: String, id: String, baseVersion: Int, title: String? = null, content: String? = null): ConversationDocument =
        api.decode<DocumentAnswer>(api.send(HttpMethod.Put, path(conversationId, id), buildJsonObject {
            title?.let { put("title", it) }
            content?.let { put("content", it) }
            put("base_version", baseVersion)
        })).document

    /** For whoever made it or opened the conversation. */
    suspend fun delete(conversationId: String, id: String) {
        api.send(HttpMethod.Delete, path(conversationId, id))
    }

    /** Take it for changing by hand, or keep holding it: a hold nobody renews ends by itself. */
    suspend fun hold(conversationId: String, id: String): ConversationDocument =
        api.post<DocumentAnswer>(path(conversationId, id) + "/editing").document

    /** Hand it back without saving. */
    suspend fun release(conversationId: String, id: String) {
        api.send(HttpMethod.Delete, path(conversationId, id) + "/editing")
    }

    /** Its kept states, latest first. */
    suspend fun versions(conversationId: String, id: String): List<DocumentVersion> =
        api.get<VersionsAnswer>(path(conversationId, id) + "/versions").versions

    suspend fun version(conversationId: String, id: String, version: Int): DocumentVersionText =
        api.get(path(conversationId, id) + "/versions/$version")

    /** Put a kept state back: a new version with that text. */
    suspend fun restore(conversationId: String, id: String, version: Int, baseVersion: Int): ConversationDocument =
        api.post<DocumentAnswer>(path(conversationId, id) + "/versions/$version/restore", buildJsonObject { put("base_version", baseVersion) }).document

    /** A copy in the member's own notes, as the document reads now. */
    suspend fun keep(conversationId: String, id: String): KeptNote =
        api.post<KeptAnswer>(path(conversationId, id) + "/keep", timeoutMillis = 60_000).note

    /** The document as a file ([format]: docx, pdf or md), streamed into [sink]. */
    suspend fun export(conversationId: String, id: String, format: String, sink: suspend (ByteReadChannel) -> Unit) {
        api.http.prepareRequest(api.url(path(conversationId, id) + "/export?format=$format")) {
            method = HttpMethod.Get
            api.token?.let { bearerAuth(it) }
            timeout { requestTimeoutMillis = 120_000; socketTimeoutMillis = 120_000 }
        }.execute { response ->
            if (!response.status.isSuccess()) throw response.toApiError()
            sink(response.bodyAsChannel())
        }
    }

    companion object {
        /** The formats a document leaves in, and what each file is. */
        val EXPORT_TYPES = mapOf(
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "pdf" to "application/pdf",
            "md" to "text/markdown",
        )
    }
}
