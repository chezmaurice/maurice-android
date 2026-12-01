package eu.chezmaurice.core.composer

import eu.chezmaurice.core.model.LinkCard
import eu.chezmaurice.core.model.TableEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ComposerState(
    val items: List<TrayItem> = emptyList(),
    val total: Int = 0,
    val over: Boolean = false,
    val tier: String = "light",
    /**
     * The domain's baked-in context, loaded with every turn but not removable
     * here: its name, how many items, what they weigh.
     */
    val lockedName: String = "",
    val lockedCount: Int = 0,
    val lockedWeight: Int = 0,
    /** Several people share the conversation: adding an item asks first whether it goes on the table. */
    val isRoom: Boolean = false,
    /** The member opened this room: they may take anything off its table. */
    val iOpened: Boolean = false,
    /** What is on the room's table, oldest first: in front of everyone, read by Maurice whoever speaks. */
    val table: List<TableEntry> = emptyList(),
    /** The entry waiting for "Share with the room" or "Keep for me". */
    val askToShare: SearchEntry? = null,
    /**
     * The household's server answers for the table. A server from before it
     * does not: then nothing is asked, and an item is kept as it always was.
     */
    val tableAvailable: Boolean = false,
    /** A share that did not go through, by the item's title: said, and the item kept instead. */
    val shareFailed: String? = null,
    /** The link cards read so far, by the address as written. */
    val linkCards: Map<String, LinkCard> = emptyMap(),
    /** Addresses whose card the member took back from the message being written. */
    val dismissedLinks: Set<String> = emptySet(),
) {
    /** What Maurice actually loads: the domain's bundle and the member's items. */
    val displayTotal: Int get() = total + lockedWeight

    /** Binary attachments: single img/pdf files and those a folder sweeps in. */
    val attachmentCount: Int get() = items.sumOf { if (it.type == ItemType.Folder) it.binaryCount else if (it.type == ItemType.File && it.na) 1 else 0 }

    val hasContext: Boolean get() = items.isNotEmpty() || lockedCount > 0

    fun has(entryId: String) = items.any { it.id == entryId }

    fun onTable(e: SearchEntry) = table.any { it.key == tableKey(e.type, e.rawId) }

    /**
     * The cards a message goes with: the addresses in its text not taken
     * back, then the articles shared into it — read ones as read, the others
     * by their site's name.
     */
    fun cardsToSend(text: String, articles: List<String> = emptyList()): List<LinkCard> =
        (LinkCard.linksIn(text).filterNot { it in dismissedLinks } + articles).distinct().take(LinkCard.MAX)
            .map { linkCards[it] ?: LinkCard.bare(it) }
}

/** An item's key on a room's table: `<type>:<id>`. */
fun tableKey(type: ItemType, rawId: String) = "${type.wire}:$rawId"

/**
 * The context tray of a conversation — what Maurice reads with each of its
 * turns (`ComposerStore.swift`). The server resolves and weighs; the app
 * edits the list, has it weighed after each change, then saves it. Bound to
 * no conversation, it is a domain editor's baked-in context, saved with the
 * domain.
 */
class ComposerStore(private val api: ComposerApi, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(ComposerState())
    val state: StateFlow<ComposerState> = _state.asStateFlow()

    private var conversationId: String? = null
    /** One edit's weigh-and-save at a time, in order. */
    private val edits = Mutex()
    private val summaryWaits = mutableSetOf<String>()
    private val chapters = HashMap<String, List<BookChapter>>()

    /**
     * The conversation on screen changed. A blank page that gathered context
     * and has just become a conversation keeps it and saves it there;
     * otherwise the tray is that conversation's saved one.
     */
    fun bind(id: String?, lockedName: String = "", lockedCount: Int = 0, lockedWeight: Int = 0) {
        _state.update { it.copy(lockedName = lockedName, lockedCount = lockedCount, lockedWeight = lockedWeight) }
        // Already there: the blank page's tray was carried over before its first turn.
        if (id != null && id == conversationId) return
        val carried = conversationId == null && id != null && _state.value.items.isNotEmpty()
        conversationId = id
        if (carried) { edit { it }; return }
        _state.update { it.copy(items = emptyList(), total = 0, over = false, tier = "light", table = emptyList(), askToShare = null, tableAvailable = false) }
        if (id == null) return
        load(id, withTable = true)
    }

    /** Read the conversation's saved tray again: the server changed it (an entry let go). */
    fun reload() {
        conversationId?.let { load(it) }
    }

    /**
     * The member's own context, weighed. [withTable]: the conversation has
     * just come on screen, and the room's table is read with it — after the
     * context and before the weighing, as iOS asks for them.
     */
    private fun load(id: String, withTable: Boolean = false) {
        scope.launch {
            edits.withLock {
                val items = quietly { api.spec(id) }
                if (withTable) {
                    val table = quietly { api.table(id) }
                    if (conversationId == id) _state.update { it.copy(table = table ?: it.table, tableAvailable = table != null) }
                }
                if (items == null || conversationId != id) return@withLock
                _state.update { it.copy(items = items) }
                reweigh()
            }
        }
    }

    /** Save the tray to a conversation just created from a blank page, before its first turn. */
    suspend fun carryTo(id: String) {
        conversationId = id
        if (_state.value.items.isEmpty()) return
        edits.withLock { quietly { api.save(id, _state.value.items) } }
    }

    /** A domain's own context, for its editor. */
    fun seed(items: List<TrayItem>) {
        conversationId = null
        _state.value = ComposerState(items = items)
        edit { it }
    }

    /** Files a document into the library and answers it as a picker entry; set by the app. */
    var uploader: (suspend (eu.chezmaurice.core.settings.Upload) -> SearchEntry?)? = null

    /** A document from the device, filed in the library and added here in one gesture. */
    suspend fun addUploaded(file: eu.chezmaurice.core.settings.Upload): Boolean {
        val entry = quietly { uploader?.invoke(file) } ?: return false
        add(entry)
        return true
    }

    /** Add an entry. In a room, ask first whether it goes on the table. */
    fun add(e: SearchEntry) {
        val s = _state.value
        if (s.has(e.id) || s.onTable(e)) return
        if (s.isRoom && s.tableAvailable && conversationId != null) { _state.update { it.copy(askToShare = e) }; return }
        keep(e)
    }

    /** Add an entry to the member's own context ("Keep for me", or alone). */
    fun keep(e: SearchEntry) {
        _state.update { it.copy(askToShare = null) }
        if (_state.value.has(e.id)) return
        edit { it + TrayItem.from(e) }
    }

    /** Tapped in the picker: off if the member holds it, on otherwise; an item on the table stays there. */
    fun toggle(e: SearchEntry) = if (_state.value.has(e.id)) remove(e.id) else add(e)

    // ── A room's table (server: services/composer/roomTable.ts) ──
    // With several people in the conversation, each item added is either put
    // on the table — in front of everyone, read by Maurice whoever speaks — or
    // kept for oneself, as before. The app asks which, every time.

    /** Who is in the conversation changed: whether it is a room, and whether the member opened it. */
    fun setRoom(isRoom: Boolean, iOpened: Boolean) = _state.update { it.copy(isRoom = isRoom, iOpened = iOpened) }

    /** The room's socket said what is on the table now. */
    fun setTable(table: List<TableEntry>) = _state.update { it.copy(table = table) }

    /** The question was dismissed: nothing is added. */
    fun dismissAsk() = _state.update { it.copy(askToShare = null) }

    /** "Share with the room": the entry goes on the table. */
    suspend fun share(e: SearchEntry) {
        _state.update { it.copy(askToShare = null) }
        if (put(TrayItem.from(e))) return
        // Not lost: kept for the member, and they are told.
        _state.update { it.copy(shareFailed = e.title) }
        keep(e)
    }

    /** The member has read that a share did not go through. */
    fun dismissShareFailed() = _state.update { it.copy(shareFailed = null) }

    /**
     * Put one of the member's own items on the table: it leaves their own
     * context (the server moves it), so it is not loaded twice.
     */
    suspend fun shareOwn(item: TrayItem) {
        if (!put(item)) { _state.update { it.copy(shareFailed = item.title) }; return }
        _state.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }) }
        edits.withLock { reweigh() }
    }

    private suspend fun put(item: TrayItem): Boolean {
        val id = conversationId ?: return false
        val table = quietly { api.putOnTable(id, item) } ?: return false
        if (conversationId == id) _state.update { it.copy(table = table) }
        return true
    }

    fun loadTable() {
        val id = conversationId ?: return
        scope.launch {
            val table = quietly { api.table(id) }
            if (conversationId == id) _state.update { it.copy(table = table ?: it.table, tableAvailable = table != null) }
        }
    }

    /** Take an item off the table — for whoever put it there, or opened the room. */
    suspend fun takeOff(key: String) {
        val id = conversationId ?: return
        val table = quietly { api.takeOffTable(id, key) } ?: return
        if (conversationId == id) _state.update { it.copy(table = table) }
    }

    /** Whether the member has this entry of the table in their Carnet, and may add it; null when the server could not say. */
    suspend fun carnetState(key: String): eu.chezmaurice.core.model.CarnetState? {
        val id = conversationId ?: return null
        return quietly { api.carnetState(id, key) }
    }

    // ── Link cards ─────────────────────────────────────────
    // An address in the field gets its card under it, as in a messaging app;
    // the household's server reads it. A card taken back with its ✕ is not
    // sent; the text keeps the address.

    private val linkLoading = mutableSetOf<String>()

    /** Ask for the card of every address in the text not read yet. */
    fun previewLinks(text: String) {
        for (url in LinkCard.linksIn(text)) {
            if (url in _state.value.linkCards || !linkLoading.add(url)) continue
            scope.launch {
                linkCard(url)
                linkLoading.remove(url)
            }
        }
    }

    /** The card of one address, kept for the composer; null when the server could not be asked. */
    suspend fun linkCard(url: String): LinkCard? =
        quietly { api.linkCard(url) }?.also { card -> _state.update { it.copy(linkCards = it.linkCards + (url to card)) } }

    /** The ✕ of a card in the composer: this message goes without it. */
    fun dismissLink(url: String) = _state.update { it.copy(dismissedLinks = it.dismissedLinks + url) }

    /** The message left: the next one starts with every card again. */
    fun linksSent() = _state.update { it.copy(dismissedLinks = emptySet()) }

    /** Whether the member has this page in their Carnet; the pair's first is false when the server could not say. */
    suspend fun linkCarnetState(url: String): Pair<Boolean, eu.chezmaurice.core.model.CarnetPlace?> =
        try { true to api.linkCarnetState(url) } catch (e: CancellationException) { throw e } catch (_: Throwable) { false to null }

    /** Save the page to the member's Carnet; where it now is, or null when it could not be. */
    suspend fun addLinkToCarnet(url: String): eu.chezmaurice.core.model.CarnetPlace? = quietly { api.addLinkToCarnet(url, conversationId) }

    /** "Add to your Carnet": where the entry now is in the member's Carnet, or null when it could not be added. */
    suspend fun addToCarnet(key: String): eu.chezmaurice.core.model.CarnetPlace? {
        val id = conversationId ?: return null
        return quietly { api.addTableItemToCarnet(id, key) }
    }

    fun remove(id: String) = edit { list -> list.filterNot { it.id == id } }

    fun update(item: TrayItem) = edit { list -> list.map { if (it.id == item.id) item else it } }

    /** Change the list, then weigh it and save it. */
    private fun edit(change: (List<TrayItem>) -> List<TrayItem>) {
        _state.update { it.copy(items = change(it.items)) }
        scope.launch {
            edits.withLock {
                reweigh()
                conversationId?.let { id -> quietly { api.save(id, _state.value.items) } }
            }
        }
    }

    private suspend fun reweigh() {
        val items = _state.value.items
        if (items.isEmpty()) { _state.update { it.copy(total = 0, over = false, tier = "light") }; return }
        val w = quietly { api.weigh(items) } ?: return
        _state.update { s ->
            // The list moved on while it was being weighed: the next weighing will say.
            if (s.items.map { it.id } != items.map { it.id }) return@update s
            val weighed = s.items.mapIndexed { i, it -> w.items.getOrNull(i)?.let(it::weighed) ?: it }
            s.copy(items = weighed, total = w.total, over = w.over, tier = w.tier)
        }
        for (it in _state.value.items) {
            if (it.type == ItemType.Conversation && (it.summaryStatus == "pending" || it.summaryStatus == "stale")) awaitSummary(it.rawId)
        }
    }

    /** A long conversation is summarised in the background: weigh and save again once it is. */
    private fun awaitSummary(id: String) {
        if (!summaryWaits.add(id)) return
        scope.launch {
            try {
                quietly { api.awaitSummary(id) } ?: return@launch
                if (_state.value.items.any { it.type == ItemType.Conversation && it.rawId == id }) edit { it }
            } finally {
                summaryWaits.remove(id)
            }
        }
    }

    // ── Books followed at the reading position ─────────────

    /** Calibre's books only: a book id that is not a number asks nothing (as on iOS). */
    fun setReadingPaused(bookId: String, paused: Boolean) = scope.launch {
        if (bookId.toIntOrNull() == null) return@launch
        quietly { api.setReadingPaused(bookId, paused) }
        edits.withLock { reweigh() }
    }

    fun resetReadingProgress(bookId: String) = scope.launch {
        if (bookId.toIntOrNull() == null) return@launch
        quietly { api.resetReadingProgress(bookId) }
        edits.withLock { reweigh() }
    }

    // ── For the cards and the picker ───────────────────────

    suspend fun resolveNote(item: TrayItem) = quietly { api.resolveNote(item) }
    suspend fun resolveFolder(item: TrayItem) = quietly { api.resolveFolder(item) }

    /** Asked once per book: an answer is kept, even an empty one; a failure is asked again (`bookChapters`). */
    suspend fun bookChapters(bookId: String): List<BookChapter> =
        chapters[bookId] ?: quietly { api.chapters(bookId) }?.also { chapters[bookId] = it } ?: emptyList()

    /** Null when the request did not complete — not the same as nothing found. */
    suspend fun search(q: String): List<SearchEntry>? = quietly { api.search(q) }

    suspend fun conversationFamilies(id: String) = quietly { api.conversationFamilies(id) }
    suspend fun setConversationFamilies(id: String, families: List<String>?) = quietly { api.setConversationFamilies(id, families) } != null

    /** Put the store in a given state without a server — previews and screenshots only. */
    fun preview(state: ComposerState) { _state.value = state }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
}
