package eu.chezmaurice.core.settings

import eu.chezmaurice.core.net.ApiClient
import eu.chezmaurice.core.net.ApiError
import io.ktor.http.HttpMethod
import io.ktor.http.encodeURLPathPart
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Settings → Models, the admin's (`ModelsPane.swift`). A household has one
 * model, everyone's: the default. The admin may offer others beside it — to
 * every member, or to some only — and change the default among the models
 * the household can call. With nothing offered, nobody is shown a choice of
 * model anywhere in the app.
 */
@Serializable
data class AdminModels(
    val members: List<Member> = emptyList(),
    @SerialName("default_model") val defaultModel: String = "",
    @SerialName("recommended_model") val recommendedModel: String? = null,
    val models: List<Row> = emptyList(),
) {
    @Serializable
    data class Row(
        val id: String,
        val name: String,
        val provider: String = "",
        val sub: String? = null,
        val desc: String? = null,
        @SerialName("is_default") val isDefault: Boolean = false,
        /** Offered to the whole household. */
        val offered: Boolean = false,
        /** The members it is given to, when not offered to all. */
        @SerialName("granted_to") val grantedTo: List<String> = emptyList(),
    )

    @Serializable
    data class Member(val id: String, @SerialName("display_name") val displayName: String = "")

    val current: Row? get() = models.firstOrNull { it.isDefault }
    val recommended: Row? get() = recommendedModel?.let { id -> models.firstOrNull { it.id == id } }
    val others: List<Row> get() = models.filterNot { it.isDefault }

    /** The models offered to all, with [id] among them or not: what `PUT …/offered` takes. */
    fun offeredWith(id: String, on: Boolean): List<String> =
        (models.filter { it.offered }.map { it.id }.toSet().let { if (on) it + id else it - id }).sorted()
}

/** `GET /api/admin/models`, `PUT …/offered`, `PUT …/:id/members`, and the default through `PATCH /api/admin/settings`. */
class AdminModelsApi(private val api: ApiClient) {
    suspend fun load(): AdminModels = api.get("/api/admin/models")

    /** The models every member may choose, beside the default. */
    suspend fun offer(ids: List<String>): AdminModels =
        api.decode(api.send(HttpMethod.Put, "/api/admin/models/offered", buildJsonObject { put("model_ids", JsonArray(ids.map(::JsonPrimitive))) }))

    /** The members one model is given to. */
    suspend fun grant(modelId: String, memberIds: List<String>): AdminModels =
        api.decode(api.send(HttpMethod.Put, "/api/admin/models/${modelId.encodeURLPathPart()}/members", buildJsonObject { put("member_ids", JsonArray(memberIds.sorted().map(::JsonPrimitive))) }))

    /** Everyone's model; the list is read again after it. */
    suspend fun setDefault(modelId: String): AdminModels {
        api.send(HttpMethod.Patch, "/api/admin/settings", buildJsonObject { put("default_model", modelId) })
        return load()
    }

    /** The household's provider, when it has a host to ask for another; a server from before the route throws. */
    suspend fun provider(): AdminProvider = api.get("/api/admin/provider")

    /**
     * Ask the host for another provider. The keys are the host's, so the
     * household asks and the host does it within a minute or so: [provider]
     * is read until `pending` is gone. 429: too many changes today; 503: the
     * provider is not available.
     */
    suspend fun setProvider(id: String): AdminProvider =
        api.decode(api.send(HttpMethod.Post, "/api/admin/provider", buildJsonObject { put("provider", id) }))

    /**
     * Think with a provider on the admin's own [key], or replace that key
     * when it is already in place. The household's server tries the key (up
     * to 15 s), then keeps it: done at once, nothing pending. The key is sent
     * once and kept nowhere here. A refusal throws; [OwnKeyRefusal.of] reads it.
     */
    suspend fun setOwnKey(id: String, key: String): AdminProvider =
        api.decode(api.send(HttpMethod.Post, "/api/admin/provider", buildJsonObject { put("provider", id); put("key", key.trim()) }))
}

/** Why a key was not taken (the `code` of `POST /api/admin/provider`). */
enum class OwnKeyRefusal(val code: String) {
    Missing("key_missing"),
    /** The provider refuses it, or it does not open the model Maurice would think with. */
    Refused("key_refused"),
    /** The provider did not answer; nothing was saved. */
    Unchecked("key_unchecked"),
    /** Another change is under way. */
    Busy("busy"),
    NotHosted("not_hosted");

    companion object {
        /** Null for any other failure. */
        fun of(e: Throwable): OwnKeyRefusal? = (e as? ApiError)?.code?.let { code -> entries.firstOrNull { it.code == code } }
    }
}

/** GET /api/admin/provider: the company whose AI answers the household, and those it may move to. */
@kotlinx.serialization.Serializable
data class AdminProvider(
    val current: String? = null,
    /** The one the host is moving the household to. */
    val pending: String? = null,
    @kotlinx.serialization.SerialName("can_change") val canChange: Boolean = false,
    val providers: List<String> = emptyList(),
    /** Those the admin brings their own key for; empty from a server that knows none. */
    @kotlinx.serialization.SerialName("own_key_providers") val ownKeyProviders: List<String> = emptyList(),
)
