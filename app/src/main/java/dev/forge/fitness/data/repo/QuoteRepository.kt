package dev.forge.fitness.data.repo

import androidx.room.withTransaction
import dev.forge.fitness.data.db.*
import dev.forge.fitness.domain.Quote
import dev.forge.fitness.domain.Quotes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A quote, the day it was shown, and whether it is a favorite. */
data class ShownQuote(val quote: Quote, val date: LocalDate, val favorite: Boolean, val position: Int = 0)
/** The quotes seen on one day, starting with the quote of the day. [more] is false once all of them were. */
data class DayQuotes(val quotes: List<ShownQuote>, val more: Boolean)

/** The daily quote, its history and the favorites. The quotes come with the app; only their ids are saved. */
class QuoteRepository(private val db: ForgeDatabase, load: () -> String) {
    private val dao = db.quotes()
    private val all by lazy { Quotes.parse(load()) }
    private val byId by lazy { all.associateBy { it.id } }

    /** The quotes of [date]. The first look at a day picks its quote and saves it, so it stays the same all day. */
    fun on(date: LocalDate): Flow<DayQuotes> = combine(dao.observeDay(date.toString()).onEach { rows -> if (rows.none { it.quoteId in byId }) add(date, 0) }, dao.observeFavorites()) { rows, favorites ->
        val ids = favorites.map { it.quoteId }.toSet()
        DayQuotes(rows.mapNotNull { r -> byId[r.quoteId]?.let { ShownQuote(it, date, r.quoteId in ids, r.position) } }, rows.size < all.size)
    }.filter { it.quotes.isNotEmpty() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Adds one more quote to [date]. [have] is how many the screen shows, so a quick second tap adds nothing. */
    suspend fun more(date: LocalDate, have: Int) = withContext(Dispatchers.IO) { add(date, have) }

    private suspend fun add(date: LocalDate, have: Int) = db.withTransaction {
        val rows = dao.days().sortedWith(compareBy({ it.date }, { it.position })); val today = rows.filter { it.date == date.toString() }
        if (today.count { it.quoteId in byId } != have || have >= all.size) return@withTransaction
        dao.upsertDay(QuoteDay(date.toString(), Quotes.next(all, rows.map { it.quoteId }).id, (today.maxOfOrNull { it.position } ?: -1) + 1))
    }

    /** Every quote that was shown, newest first. */
    val history: Flow<List<ShownQuote>> = combine(dao.observeDays(), dao.observeFavorites()) { days, favorites ->
        val ids = favorites.map { it.quoteId }.toSet()
        days.mapNotNull { d -> byId[d.quoteId]?.let { ShownQuote(it, LocalDate.parse(d.date), d.quoteId in ids, d.position) } }
    }.flowOn(Dispatchers.IO)

    /** The favorites, last added first. */
    val favorites: Flow<List<Quote>> = dao.observeFavorites().map { rows -> rows.mapNotNull { byId[it.quoteId] } }.flowOn(Dispatchers.IO)
    suspend fun setFavorite(id: String, on: Boolean) = if (on) dao.addFavorite(FavoriteQuote(id, System.currentTimeMillis())) else dao.removeFavorite(id)

    companion object { const val FILE = "forge_quotes.json" }
}
