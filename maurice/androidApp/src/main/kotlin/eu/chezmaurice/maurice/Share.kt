package eu.chezmaurice.maurice

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import eu.chezmaurice.carnet.share.CarnetShare
import eu.chezmaurice.carnet.share.SharedFile
import eu.chezmaurice.core.carnet.isLibraryBook
import eu.chezmaurice.maurice.chat.ShareInbox
import eu.chezmaurice.maurice.chat.SharedDraft
import eu.chezmaurice.maurice.sections.AppSections
import eu.chezmaurice.maurice.sections.Section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Read what another app shared (ACTION_SEND / ACTION_SEND_MULTIPLE).
 *
 * Since Carnet is a section of the app (7 December 2026; iOS: one share
 * sheet for both), a page — an address — or a book (EPUB, PDF) goes to
 * Carnet's sheet: kept with a note, or, one line further, talked over with
 * Maurice. Text with no address and photos are the composer's, as before.
 */
fun takeShare(context: Context, intent: Intent?) {
    val action = intent?.action ?: return
    if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return
    val uris: List<Uri> = when (action) {
        Intent.ACTION_SEND -> listOfNotNull(intent.stream())
        else -> intent.streams()
    }
    // Taken once: a rotation must not share it again.
    intent.action = null
    val fromText = ShareInbox.fromText(intent.getStringExtra(Intent.EXTRA_TEXT), intent.getStringExtra(Intent.EXTRA_SUBJECT))
    if (uris.isEmpty() && fromText?.url != null) {
        CarnetShare.offer(fromText.url, fromText.title)
        AppSections.current = Section.Carnet
        return
    }
    val book = uris.singleOrNull()?.let { sharedFile(context, it, intent.type) }?.takeIf { isLibraryBook(it.name) }
    if (book != null) {
        CarnetShare.offerFile(book)
        AppSections.current = Section.Carnet
        return
    }
    val images = uris.mapNotNull { uri -> runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
    val draft = (fromText ?: SharedDraft()).copy(images = images)
    if (draft.url != null || draft.text != null || draft.images.isNotEmpty()) ShareInbox.put(draft)
}

/**
 * A shared stream, named as the sending app names it — with the extension
 * its type implies when it gave none: the extension is how a book is told.
 */
private fun sharedFile(context: Context, uri: Uri, type: String?): SharedFile {
    val resolver = context.contentResolver
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "shared-file"
    var size: Long? = null
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    }
    val mime = type ?: resolver.getType(uri)
    if (!name.contains('.')) when (mime) {
        "application/epub+zip" -> name += ".epub"
        "application/pdf" -> name += ".pdf"
    }
    return SharedFile(name, size) {
        withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw java.io.IOException("Unreadable file") }
    }
}

private fun Intent.stream(): Uri? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
    else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_STREAM)

private fun Intent.streams(): List<Uri> =
    if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    else @Suppress("DEPRECATION") getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
