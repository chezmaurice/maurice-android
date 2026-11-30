package eu.chezmaurice.maurice.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.chezmaurice.core.composer.ComposerStore
import eu.chezmaurice.core.model.CarnetPlace
import eu.chezmaurice.core.model.LinkCard
import eu.chezmaurice.maurice.chat.legible
import eu.chezmaurice.maurice.domains.LocalAccent
import eu.chezmaurice.ui.L
import eu.chezmaurice.ui.LocalMauriceTheme
import kotlinx.coroutines.launch

/**
 * The card of an address (`LinkCardView`): the page's picture when it has
 * one, its site, its title, a line of what it says — as the household's
 * server read it. [onTap] null in the composer: the card is not sent yet,
 * there is nothing to open.
 */
@Composable
fun LinkCardView(card: LinkCard, serverUrl: String, coverHeight: Dp = 170.dp, modifier: Modifier = Modifier, onTap: (() -> Unit)? = null) {
    val theme = LocalMauriceTheme.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.widthIn(max = 360.dp).fillMaxWidth().clip(shape).background(theme.bg).border(0.6.dp, theme.rule, shape)
            .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier),
    ) {
        card.image?.takeIf { it.isNotEmpty() }?.let { path ->
            val image = if (path.startsWith("http")) path else serverUrl.trimEnd('/') + path
            AsyncImage(
                image, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(coverHeight).background(theme.rule.copy(alpha = 0.4f)),
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(card.site.uppercase(), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, letterSpacing = 0.5.sp, color = theme.inkMute, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(card.title.ifEmpty { card.url }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (card.description.isNotEmpty()) Text(card.description, fontSize = 12.5.sp, color = theme.inkSoft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Where an entry is in the member's Carnet: the Carnet app where it is installed, else its page in their garden. */
@Composable
internal fun rememberCarnetPlaceOpener(): (CarnetPlace) -> Unit {
    val uri = LocalUriHandler.current
    return { place ->
        val inCarnet = place.ref.isNotEmpty() && runCatching { uri.openUri("carnet://entry/${place.ref}") }.isSuccess
        if (!inCarnet) place.webPath?.let { runCatching { uri.openUri(it) } }
    }
}

/**
 * Tapping a link's card (`opensLink`): a choice under the article's title —
 * the browser, Carnet when the article is there, else saving it to Carnet —
 * or cancel. When Carnet does not answer, the browser is still offered.
 * Without the composer's store (a conversation held in Carnet), the browser.
 */
@Composable
fun rememberLinkOpener(store: ComposerStore?): (LinkCard) -> Unit {
    val open = rememberCardOpener(store)
    return { card -> open(card, null) }
}

/**
 * The same choice for a card whose place in the member's Carnet is already
 * known (the entry a conversation is held from): the browser or Carnet, with
 * nothing to ask the server and nothing to save. A card with no address — a
 * book, a series — opens in Carnet at once.
 */
@Composable
fun rememberCardOpener(store: ComposerStore?): (LinkCard, CarnetPlace?) -> Unit {
    val theme = LocalMauriceTheme.current
    val accent = legible(LocalAccent.current, theme.isDark)
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val show = rememberCarnetPlaceOpener()
    /** The card tapped, whether Carnet answered, and where the article is there. */
    var choosing by remember { mutableStateOf<Triple<LinkCard, Boolean, CarnetPlace?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    choosing?.let { (card, answered, place) ->
        AlertDialog(
            onDismissRequest = { choosing = null },
            containerColor = theme.surface,
            title = { Text(card.title.ifEmpty { card.url }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { choosing = null; runCatching { uri.openUri(card.url) } }) { Text(L("link.open.browser"), color = accent) }
                    if (place != null) TextButton(onClick = { choosing = null; show(place) }) { Text(L("link.open.carnet"), color = accent) }
                    else if (answered && store != null) TextButton(onClick = {
                        choosing = null
                        scope.launch { store.addLinkToCarnet(card.url)?.let(show) ?: run { failed = true } }
                    }) { Text(L("link.add.carnet"), color = accent) }
                    TextButton(onClick = { choosing = null }) { Text(L("common.cancel"), color = theme.inkSoft) }
                }
            },
        )
    }
    if (failed) AlertDialog(
        onDismissRequest = { failed = false },
        containerColor = theme.surface,
        text = { Text(L("table.carnet.failed"), color = theme.ink) },
        confirmButton = { TextButton(onClick = { failed = false }) { Text("OK", color = theme.ink) } },
    )
    return { card, known ->
        if (known != null) { if (card.url.isEmpty()) show(known) else choosing = Triple(card, false, known) }
        else if (store == null) runCatching { uri.openUri(card.url) }
        else scope.launch {
            val (answered, place) = store.linkCarnetState(card.url)
            choosing = Triple(card, answered, place)
        }
    }
}
