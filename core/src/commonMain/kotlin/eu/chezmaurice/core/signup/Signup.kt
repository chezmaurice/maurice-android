package eu.chezmaurice.core.signup

import eu.chezmaurice.core.net.MauriceJson
import eu.chezmaurice.core.store.KeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * « Créer mon Maurice » (`SignupViews.swift`, cc5b99d): a hosted Maurice made
 * from the app, by the hosting service's tower — no store involved, so the
 * same on `main` and `foss`. The form (first name, an address checked as it
 * is typed, suggestions, e-mail, terms), then the wait every entry by mail
 * shares (MailEntry.kt): the click on the mailed link is enough.
 */

/** The tower iOS builds in (`Tower.baseURL`): where hosted Maurices are made. */
const val SIGNUP_TOWER_URL = "https://account.chezmaurice.eu"

/**
 * The tower this run talks to: [SIGNUP_TOWER_URL], unless a debug build was
 * pointed at one on the developer's machine to try the entry by mail end to
 * end (iOS's `-MauriceTowerURL` launch argument). Set once, at launch.
 */
var towerBaseUrl: String = SIGNUP_TOWER_URL

/** The zone hosted households live under: account.chezmaurice.eu → chezmaurice.eu (`Tower.zone`). */
fun towerZone(towerUrl: String = towerBaseUrl): String {
    val host = runCatching { Url(towerUrl.trimEnd('/')).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return "chezmaurice.eu"
    val labels = host.split('.')
    return if (labels.size > 2) labels.drop(1).joinToString(".") else host
}

/**
 * The access code a sign-up link carries (`Tower.accessCode`): what makes a
 * Maurice, not what enters one. Either a link to the tower with `?code=…`
 * (the QR code the operator shows, read by the camera or pasted), or
 * `maurice://signup?code=…` (the "Open" button of the tower's page).
 * Null for anything else.
 */
fun accessCode(text: String, towerUrl: String = towerBaseUrl): String? {
    val raw = text.trim()
    val url = runCatching { Url(raw) }.getOrNull() ?: return null
    val code = url.parameters["code"]?.takeIf { it.isNotEmpty() } ?: return null
    val scheme = raw.substringBefore(':', "").lowercase()
    val host = url.host.lowercase()
    return when (scheme) {
        "maurice" -> code.takeIf { host == "signup" }
        "https", "http" -> code.takeIf { host.isNotEmpty() && host == runCatching { Url(towerUrl).host.lowercase() }.getOrNull() }
        else -> null
    }
}

/**
 * The name an address has under the hosted zone (`EntrySheet.hostedName`):
 * "odile" from "odile.chezmaurice.eu", from "https://odile.chezmaurice.eu/",
 * or from "odile" alone. Null for any other address.
 */
fun hostedName(raw: String, zone: String = towerZone()): String? {
    var s = raw.trim().lowercase()
    for (scheme in listOf("https://", "http://")) if (s.startsWith(scheme)) s = s.removePrefix(scheme)
    s = s.trimEnd('/')
    s = s.removeSuffix(".$zone")
    if (s.isEmpty() || s == "localhost" || '.' in s || '/' in s || ':' in s) return null
    return s
}

/**
 * The network knows no such name (`PairingView.isNoHost`). For an address
 * just made this is not a refusal: a resolver asked before the name existed
 * keeps its "no such name" for up to half an hour (the zone's negative TTL).
 */
fun isNoHost(e: Throwable): Boolean {
    var cause: Throwable? = e
    repeat(8) {
        val c = cause ?: return false
        val name = c::class.simpleName.orEmpty()
        if (name == "UnknownHostException" || name == "UnresolvedAddressException") return true
        if (c.message?.contains("Unable to resolve host", ignoreCase = true) == true) return true
        cause = c.cause
    }
    return false
}

/** `GET /api/names/<name>`: whether the address is free; `reason` taken | reserved | shape. */
@Serializable data class NameCheck(val ok: Boolean, val name: String? = null, val reason: String? = null)

@Serializable private data class Suggestions(val suggestions: List<Suggestion> = emptyList()) {
    @Serializable data class Suggestion(val name: String, val ok: Boolean)
}
@Serializable private data class Poll(val poll: String)
@Serializable private data class Attested(val attestation: String)

/**
 * A refusal from the tower: its code (`error`, else `http_<status>`) and,
 * when it gave one, a sentence in the reader's language (`message`).
 */
class SignupRefusal(val status: Int, val code: String, val said: String?) : Exception(said ?: code)

/** JSON to and from the tower: no member token goes there (`TowerClient`). */
class SignupTower(private val http: HttpClient, baseUrl: String = towerBaseUrl, private val language: String? = null) {
    val base = baseUrl.trimEnd('/')

    /** The zone hosted households live under: account.chezmaurice.eu → chezmaurice.eu. */
    val zone: String get() = towerZone(base)

    suspend fun checkName(name: String): NameCheck =
        send(HttpMethod.Get, "/api/names/" + name.encodeURLPathPart(), null, NameCheck.serializer())

    /** Free addresses to choose from, made from the first name: four at most. */
    suspend fun suggest(firstName: String): List<String> =
        send(HttpMethod.Get, "/api/suggest?q=" + firstName.encodeURLParameter(), null, Suggestions.serializer())
            .suggestions.filter { it.ok }.map { it.name }.take(4)

    /**
     * Sends the form; answers the secret to ask after the request with
     * ([request]). The `device` is what tells the tower this app enters by
     * mail: no access code, no provider, and the terms shown on the form
     * taken as accepted.
     */
    suspend fun signup(firstName: String, name: String, email: String, lang: String, device: EntryDevice): String =
        send(HttpMethod.Post, "/api/app/signup", buildJsonObject {
            put("first_name", firstName); put("name", name); put("email", email); put("lang", lang); put("device", device.json())
        }.toString(), Poll.serializer()).poll

    /**
     * The sign-up of a request in `to_create` ([poll]): its address already answered a mail, so
     * none is given and no confirmation leaves; the same request goes on. Answers the same poll;
     * `410 gone` when the request is no longer in `to_create`.
     */
    suspend fun signupProved(poll: String, firstName: String, name: String, lang: String, device: EntryDevice): String =
        send(HttpMethod.Post, "/api/app/signup", buildJsonObject {
            put("poll", poll); put("first_name", firstName); put("name", name); put("lang", lang); put("device", device.json())
        }.toString(), Poll.serializer()).poll

    /**
     * `POST /api/app/enter`: a link to enter ([use] `enter`), or to choose a new PIN (`pin`).
     * `speaks`: this app follows a request to `to_create`, so the mail to an address no Maurice
     * knows may offer to make one.
     */
    suspend fun enter(email: String, lang: String, device: EntryDevice, use: String): EntryPoll =
        send(HttpMethod.Post, "/api/app/enter", buildJsonObject {
            put("email", email); put("lang", lang); put("use", use); put("device", device.json())
            put("speaks", buildJsonArray { add("to_create") })
        }.toString(), EntryPoll.serializer())

    /** What became of a sign-up, an entry or a PIN request alike. */
    suspend fun request(poll: String): EntryRequest =
        send(HttpMethod.Get, "/api/app/requests/" + poll.encodeURLPathPart(), null, EntryRequest.serializer())

    /** The tower's signature that the address answered, over the [nonce] that household gave. */
    suspend fun attest(poll: String, server: String, nonce: String): String =
        send(HttpMethod.Post, "/api/app/requests/${poll.encodeURLPathPart()}/attest", buildJsonObject {
            put("server", server); put("nonce", nonce)
        }.toString(), Attested.serializer()).attestation

    /** A mailed link the app was opened with; [poll] proves a request is this app's own. */
    suspend fun openLink(token: String, poll: String?): LinkOpened =
        send(HttpMethod.Post, "/api/app/links/open", buildJsonObject {
            put("token", token); if (poll != null) put("poll", poll)
        }.toString(), LinkOpened.serializer())

    /** An invitation becomes a request already approved for its one household; this alone consumes it. */
    suspend fun exchange(token: String, device: EntryDevice): String =
        send(HttpMethod.Post, "/api/app/invitations/exchange", buildJsonObject {
            put("token", token); put("device", device.json())
        }.toString(), Poll.serializer()).poll

    private fun EntryDevice.json() = buildJsonObject { put("kind", kind); put("label", label) }

    private suspend fun <T> send(method: HttpMethod, path: String, body: String?, serializer: KSerializer<T>): T {
        val response = http.request("$base$path") {
            this.method = method
            header("Accept", "application/json")
            language?.let { header("Accept-Language", it) }
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val refusal = runCatching { MauriceJson.parseToJsonElement(text).jsonObject }.getOrNull()
            val code = refusal?.get("error")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            val said = refusal?.get("message")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
            throw SignupRefusal(response.status.value, code ?: "http_${response.status.value}", said)
        }
        return MauriceJson.decodeFromString(serializer, text)
    }
}

/**
 * The sign-up under way, kept on the device: the secret the tower gave for
 * asking after it, with the session's secrets. Quitting the app between the form and the confirmation
 * mail loses nothing; it is forgotten once the Maurice is joined, or once
 * the tower no longer knows it.
 */
object SignupPoll {
    private const val KEY = "maurice.signup.poll"
    /** Kept with the session's secrets; one an earlier version left in the preferences moves there on the first read. */
    fun saved(store: KeyValueStore): String? {
        store.get(KEY)?.let { old ->
            if (old.isNotEmpty() && store.getSecret(KEY).isNullOrEmpty()) store.putSecret(KEY, old)
            store.put(KEY, null)
        }
        return store.getSecret(KEY)?.takeIf { it.isNotEmpty() }
    }
    fun save(store: KeyValueStore, poll: String?) {
        store.put(KEY, null); store.putSecret(KEY, poll)
        if (poll == null) store.put("$KEY.email", null)
    }
    /** The address the confirmation went to, to name it on the wait. */
    fun email(store: KeyValueStore): String? = store.get("$KEY.email")
    fun saveEmail(store: KeyValueStore, email: String?) = store.put("$KEY.email", email)
}
