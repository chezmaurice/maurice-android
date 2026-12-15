package eu.chezmaurice.core.chat

import eu.chezmaurice.core.model.ConversationDocument
import eu.chezmaurice.core.model.DocumentRefusal
import eu.chezmaurice.core.model.DocumentVersion
import eu.chezmaurice.core.model.DocumentVersionText
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the panel says above the text, until the next thing done. */
sealed interface DocumentNotice {
    data class Refused(val why: DocumentRefusal) : DocumentNotice

    /** The hold was lost to someone else while the editor was open: the text typed is still there. */
    data object HoldLost : DocumentNotice
    /** A copy is in the member's notes, under this title. */
    data class Kept(val title: String) : DocumentNotice
    data object KeepFailed : DocumentNotice
}

/** The document open beside the thread, as its panel shows it. */
data class DocumentView(
    /** The document with its text, once read. */
    val document: ConversationDocument? = null,
    /** It could not be read, and nothing of it is on screen. */
    val loadError: String? = null,
    /** The server no longer has it (404). */
    val gone: Boolean = false,
    /** This member holds it and is changing it by hand. */
    val editing: Boolean = false,
    val saving: Boolean = false,
    /** A file is being fetched, a copy kept. */
    val busy: Boolean = false,
    val notice: DocumentNotice? = null,
)

/**
 * One document, open in its panel (`DocumentPanel` on iOS): read, taken for
 * changing by hand and held while the editor is open, saved from the version
 * it started from, its past states, a file of it, a copy in one's notes.
 *
 * It follows the conversation's list ([follow]): when Maurice or someone else
 * changes the document, the text is read again — unless this member is in the
 * middle of changing it, whose text is never replaced under their hands.
 */
class DocumentSession(
    private val api: DocumentsApi,
    val conversationId: String,
    val documentId: String,
    private val scope: CoroutineScope,
    /** The document as the server last answered it: the conversation's list follows. */
    private val onChanged: (ConversationDocument) -> Unit = {},
    /** The server no longer has it. */
    private val onGone: (String) -> Unit = {},
    /** The server lets go of a hold after 120 s without a word. */
    private val renewMillis: Long = 45_000,
) {
    private val _view = MutableStateFlow(DocumentView())
    val view: StateFlow<DocumentView> = _view.asStateFlow()

    private var holding: Job? = null
    private var reading: Job? = null

    /** Put the session in a given state without a server — previews and tests only. */
    fun seed(view: DocumentView) { _view.value = view }

    /** Read the document and its text. A failure keeps what was on screen. */
    suspend fun load() {
        try {
            val read = api.get(conversationId, documentId)
            // Taken for editing meanwhile: the editor's text is the member's.
            if (_view.value.editing) return
            _view.update { it.copy(document = read, loadError = null, gone = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val why = DocumentRefusal.of(e)
            if (why is DocumentRefusal.Gone) gone()
            else _view.update { if (it.document == null) it.copy(loadError = (why as? DocumentRefusal.Other)?.message ?: e.message.orEmpty()) else it }
        }
    }

    /**
     * What the conversation's list says of the document now. A version other
     * than the one on screen: the text is read again (Maurice wrote in it,
     * someone saved, the app came back to a household that moved on).
     */
    fun follow(listed: ConversationDocument?) {
        val view = _view.value
        if (listed == null || view.editing || view.gone) return
        val shown = view.document ?: return
        if (listed.version == shown.version || reading?.isActive == true) return
        reading = scope.launch { load() }
    }

    /** Take the document for changing by hand. False when it is refused: the notice says why. */
    suspend fun startEditing(): Boolean {
        _view.update { it.copy(notice = null) }
        return try {
            val held = api.hold(conversationId, documentId)
            _view.update { it.copy(document = held, editing = true, loadError = null) }
            onChanged(held)
            keepHolding()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            refused(e)
            false
        }
    }

    /** While the editor is open the hold is renewed; a renewal that fails is tried again at the next. */
    private fun keepHolding() {
        holding?.cancel()
        holding = scope.launch {
            while (true) {
                delay(renewMillis)
                try {
                    api.hold(conversationId, documentId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Lost to someone else (the hold ran out while the app slept): said, the text stays.
                    val why = DocumentRefusal.of(e)
                    if (why is DocumentRefusal.Gone) refused(e)
                    if (why is DocumentRefusal.BeingEdited) {
                        why.document?.let(onChanged)
                        _view.update { it.copy(notice = DocumentNotice.HoldLost) }
                    }
                }
            }
        }
    }

    /** Leave the editor without saving: the document is handed back and read again. */
    suspend fun cancelEditing() {
        if (!_view.value.editing) return
        holding?.cancel()
        _view.update { it.copy(editing = false, notice = null) }
        runCatching { api.release(conversationId, documentId) }.onFailure { if (it is CancellationException) throw it }
        if (!_view.value.gone) load()
    }

    /**
     * Save what was typed, from the version the editor started from. True
     * when the server took it (the document is then handed back). Refused —
     * it moved meanwhile, someone else holds it —, the editor stays open with
     * its text: nothing is lost to a refusal.
     */
    suspend fun save(title: String, content: String): Boolean {
        val view = _view.value
        val base = view.document ?: return false
        if (!view.editing || view.saving) return false
        _view.update { it.copy(saving = true) }
        return try {
            val saved = api.save(conversationId, documentId, base.version, title = title.trim().ifEmpty { base.title }, content = content)
            holding?.cancel()
            _view.update { it.copy(document = saved, editing = false, saving = false, notice = null) }
            onChanged(saved)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _view.update { it.copy(saving = false) }
            refused(e)
            false
        }
    }

    /**
     * Before the member's message goes to Maurice: what they are typing in
     * the document is saved first. Maurice writes in a document its asker
     * holds, and the editor's text would then start from an older version and
     * be refused. True when there is nothing to save, or it is saved.
     */
    suspend fun saveBeforeAsking(title: String, content: String): Boolean =
        if (_view.value.editing) save(title, content) else true

    /** A copy in the member's own notes. */
    suspend fun keep() = working {
        try {
            val note = api.keep(conversationId, documentId)
            _view.update { it.copy(notice = DocumentNotice.Kept(note.title)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (DocumentRefusal.of(e) is DocumentRefusal.Gone) gone() else _view.update { it.copy(notice = DocumentNotice.KeepFailed) }
        }
    }

    /** The document as a file, streamed into [sink]. True when it is written. */
    suspend fun export(format: String, sink: suspend (ByteReadChannel) -> Unit): Boolean = working {
        attempt { api.export(conversationId, documentId, format, sink) } != null
    }

    /** Take the document away, for everyone. True when it is done. */
    suspend fun delete(): Boolean {
        val done = attempt { api.delete(conversationId, documentId) } != null
        if (done) gone()
        return done
    }

    /** Its kept states, latest first; null when they could not be read. */
    suspend fun versions(): List<DocumentVersion>? = attempt { api.versions(conversationId, documentId) }

    suspend fun version(version: Int): DocumentVersionText? = attempt { api.version(conversationId, documentId, version) }

    /** Put a kept state back, as a new version. True when it is done. */
    suspend fun restore(version: Int): Boolean {
        val base = _view.value.document ?: return false
        val restored = attempt { api.restore(conversationId, documentId, version, base.version) } ?: return false
        _view.update { it.copy(document = restored, notice = null) }
        onChanged(restored)
        return true
    }

    fun dismissNotice() = _view.update { it.copy(notice = null) }

    /** The panel closes: a document still held is handed back. */
    fun close() {
        holding?.cancel()
        reading?.cancel()
        if (_view.value.editing) {
            _view.update { it.copy(editing = false) }
            scope.launch { runCatching { api.release(conversationId, documentId) } }
        }
    }

    private fun gone() {
        holding?.cancel()
        _view.update { it.copy(gone = true, saving = false, busy = false, notice = null) }
        onGone(documentId)
    }

    private fun refused(e: Throwable) {
        val why = DocumentRefusal.of(e)
        when (why) {
            is DocumentRefusal.Gone -> { gone(); return }
            // The answer says who holds it, or how it reads now: the list follows.
            is DocumentRefusal.BeingEdited -> why.document?.let(onChanged)
            is DocumentRefusal.Stale -> why.document?.let(onChanged)
            else -> {}
        }
        _view.update { it.copy(notice = DocumentNotice.Refused(why)) }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        refused(e)
        null
    }

    private suspend fun <T> working(block: suspend () -> T): T {
        _view.update { it.copy(busy = true, notice = null) }
        try {
            return block()
        } finally {
            _view.update { it.copy(busy = false) }
        }
    }
}
