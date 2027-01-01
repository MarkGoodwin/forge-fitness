package dev.forge.fitness.ui.quotes

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.forge.fitness.ForgeApp
import dev.forge.fitness.data.repo.DayQuotes
import dev.forge.fitness.data.repo.ShownQuote
import dev.forge.fitness.domain.Quote
import dev.forge.fitness.domain.QuoteKind
import dev.forge.fitness.ui.common.*
import dev.forge.fitness.ui.theme.Forge
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val day = DateTimeFormatter.ofPattern("MMMM d, yyyy")

/** The quote of the day, on Today. The arrows or a swipe go through more of them. */
@Composable
fun QuoteCard(d: DayQuotes, favorite: (String, Boolean) -> Unit, more: (LocalDate, Int) -> Unit, past: () -> Unit) {
    val date = d.quotes.first().date; val last = d.quotes.lastIndex
    // Starts at the quote of the day. One past the end means the next quote is on its way.
    var page by rememberSaveable(date.toString()) { mutableIntStateOf(0) }
    val at = page.coerceIn(0, last); val q = d.quotes[at]
    val next by rememberUpdatedState { if (at < last) page = at + 1 else if (d.more) { page = last + 1; more(date, d.quotes.size) } }
    val previous by rememberUpdatedState { if (at > 0) page = at - 1 }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Edge, vertical = 8.dp).clip(MaterialTheme.shapes.medium).background(Forge.colors.surface)
            .border(1.dp, Forge.colors.line, MaterialTheme.shapes.medium).pointerInput(Unit) {
                var moved = 0f
                detectHorizontalDragGestures({ moved = 0f }, { if (moved > 48.dp.toPx()) previous() else if (moved < -48.dp.toPx()) next() }) { _, by -> moved += by }
            }.padding(start = 16.dp, end = 4.dp, bottom = 4.dp).testTag("quote"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((if (at == 0) "Daily inspiration" else "${at + 1} of ${last + 1} today") + " · ${q.quote.theme.replaceFirstChar(Char::uppercase)}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
            // At the top, so they stay under your thumb when the next quote is longer.
            IconAction(ForgeIcons.Left, "Previous quote", { previous() }, enabled = at > 0); IconAction(ForgeIcons.Right, "Next quote", { next() }, enabled = at < last || d.more)
        }
        Text("“${q.quote.quote}”", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = Alignment.CenterVertically) { Attribution(q.quote, Modifier.weight(1f)); Favorite(q.favorite) { favorite(q.quote.id, it) }; IconAction(ForgeIcons.History, "Past quotes", past, tint = Forge.colors.textMuted) }
    }
}

@Composable
private fun Favorite(on: Boolean, set: (Boolean) -> Unit) =
    IconAction(if (on) ForgeIcons.StarOn else ForgeIcons.Star, if (on) "Remove from favorites" else "Add to favorites", { set(!on) }, tint = if (on) Forge.colors.accent else Forge.colors.textMuted)

/** Who said it. A tap opens the source in the browser, which is the only part that needs a connection. */
@Composable
private fun Attribution(q: Quote, modifier: Modifier = Modifier) {
    val open = LocalUriHandler.current; var failed by remember { mutableStateOf(false) }
    Row(modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Open the source") { failed = runCatching { open.openUri(q.sourceUrl) }.isFailure }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(q.attribution, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.accent)
        Spacer(Modifier.width(6.dp)); Icon(ForgeIcons.Link, null, Modifier.size(16.dp), tint = Forge.colors.accent)
    }
    if (failed) AlertDialog({ failed = false }, { TextButton({ failed = false }) { Text("OK") } }, title = { Text("No app can open this link") }, text = { Text("${q.source}\n\n${q.sourceUrl}") })
}

/** Quotes that have been shown, and the favorites. */
@Composable
fun QuoteList(app: ForgeApp, back: () -> Unit) {
    val history by app.quotes.history.collectAsStateWithLifecycle(null); val saved by app.quotes.favorites.collectAsStateWithLifecycle(null)
    var favorites by rememberSaveable { mutableStateOf(false) }; var kind by rememberSaveable { mutableStateOf<QuoteKind?>(null) }
    val past = history ?: return; val stars = saved ?: return
    val rows: List<Pair<ShownQuote?, Quote>> = (if (favorites) stars.map { null to it } else past.map { it to it.quote }).filter { kind == null || it.second.kind == kind }
    val ids = stars.map { it.id }.toSet()
    SubScreen("Quotes", back) { p -> LazyColumn(Modifier.fillMaxSize().testTag("quotes"), contentPadding = p) {
        item { Choices(listOf(false, true), { it == favorites }, { if (it) "Favorites" else "Past quotes" }, { favorites = it }, Modifier.padding(horizontal = Edge)) }
        item { Choices(listOf(null) + QuoteKind.entries, { it == kind }, { it?.label ?: "All" }, { kind = it }, Modifier.padding(horizontal = Edge)) }
        if (rows.isEmpty()) item { when {
            kind != null -> EmptyState("Nothing here yet", if (favorites) "None of your favorites are in this group." else "No quote from this group has been shown yet.")
            favorites -> EmptyState("No favorites yet", "Tap the star on a quote to keep it here.")
            else -> EmptyState("No past quotes yet", "Quotes you have seen on Today are added here.")
        } }
        items(rows, { (shown, q) -> shown?.let { "${it.date} ${it.position}" } ?: q.id }) { (shown, q) ->
            Column(Modifier.padding(start = Edge, end = 8.dp, top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(shown?.date?.format(day) ?: q.kind.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Forge.colors.textMuted)
                    Favorite(q.id in ids) { on -> app.launchWrite { app.quotes.setFavorite(q.id, on) } }
                }
                Text("“${q.quote}”", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
                q.original?.let { Text("Original wording: “$it”", Modifier.padding(end = 12.dp, top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Forge.colors.textMuted) }
                Attribution(q); HorizontalDivider(color = Forge.colors.line)
            }
        }
        if (rows.any { it.second.kind == QuoteKind.SCRIPTURE }) item { Text(NIV, Modifier.padding(Edge, 16.dp), style = MaterialTheme.typography.bodySmall, color = Forge.colors.textMuted) }
    } }
}

private const val NIV = "Scripture quotations taken from The Holy Bible, New International Version® NIV®. Copyright © 1973, 1978, 1984, 2011 by Biblica, Inc.™ Used by permission. All rights reserved worldwide."
