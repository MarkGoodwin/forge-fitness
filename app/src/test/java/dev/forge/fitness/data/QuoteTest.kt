package dev.forge.fitness.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.forge.fitness.data.db.*
import dev.forge.fitness.data.repo.QuoteRepository
import dev.forge.fitness.data.transfer.*
import dev.forge.fitness.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class QuoteTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val text = context.assets.open(QuoteRepository.FILE).bufferedReader().use { it.readText() }
    private val all = Quotes.parse(text)
    private val db = Room.inMemoryDatabaseBuilder(context, ForgeDatabase::class.java).allowMainThreadQueries().build()
    private fun repo() = QuoteRepository(db) { text }
    private val start = LocalDate.of(2027, 1, 1)
    @After fun close() = db.close()

    @Test fun theFileHas150QuotesWithSourcesInFourGroups() {
        assertEquals(150, all.map { it.id }.toSet().size); assertEquals(150, all.map { it.quote }.toSet().size)
        assertTrue(all.all { it.quote.isNotBlank() && it.attribution.isNotBlank() && it.sourceUrl.startsWith("https://") })
        assertEquals(mapOf(QuoteKind.SCRIPTURE to 95, QuoteKind.CHRISTIAN to 25, QuoteKind.INSPIRATIONAL to 15, QuoteKind.SPORTS to 15), all.groupingBy { it.kind }.eachCount())
        assertEquals(setOf("old_testament", "new_testament", "christian_figure", "inspirational_figure", "sports_figure"), all.map { it.category }.toSet())
    }

    @Test fun nothingRepeatsUntilAllHaveBeenShown() = runBlocking {
        val r = repo(); val shown = (0L until 320).map { r.on(start.plusDays(it)).first().quotes.single().quote.id }
        assertEquals(150, shown.take(150).toSet().size)
        shown.windowed(150).forEach { assertEquals(150, it.toSet().size) }
    }

    @Test fun aDayKeepsItsQuoteAfterARestartAndSkippedDaysUseNone() = runBlocking {
        val first = repo().on(start).first().quotes.single().quote
        assertEquals(first, repo().on(start).first().quotes.single().quote)
        val later = repo().on(start.plusDays(9)).first().quotes.single().quote
        assertNotEquals(first, later); assertEquals("travel back over midnight", first, repo().on(start).first().quotes.single().quote)
        assertEquals(listOf(later to start.plusDays(9), first to start), repo().history.first().map { it.quote to it.date })
    }

    @Test fun lookingTwiceAtOncePicksOneQuote() = runBlocking {
        val r = repo(); assertEquals(1, List(8) { async { r.on(start).first().quotes.single().quote.id } }.awaitAll().toSet().size); assertEquals(1, db.quotes().days().size)
    }

    @Test fun pagingAddsQuotesThatAreNotShownAgainOnLaterDays() = runBlocking {
        val r = repo(); val first = r.on(start).first().quotes.single().quote
        List(4) { async { r.more(start, 1) } }.awaitAll(); assertEquals("a quick second tap adds nothing", 2, r.on(start).first().quotes.size)
        r.more(start, 2); val day = repo().on(start).first().quotes.map { it.quote.id }
        assertEquals(3, day.toSet().size); assertEquals("the quote of the day stays first", first.id, day.first())
        assertEquals(day.reversed(), r.history.first().map { it.quote.id })
        val later = (1L..147L).map { r.on(start.plusDays(it)).first().quotes.single().quote.id }
        assertEquals(150, (day + later).toSet().size); assertEquals("then the oldest comes back", first.id, r.on(start.plusDays(148)).first().quotes.single().quote.id)
    }

    @Test fun oneDayStopsAfterAllQuotes() = runBlocking {
        val r = repo(); r.on(start).first(); repeat(160) { r.more(start, minOf(it + 1, 150)) }
        r.on(start).first().let { d -> assertEquals(150, d.quotes.map { it.quote.id }.toSet().size); assertEquals(150, d.quotes.size); assertFalse(d.more) }
    }

    @Test fun favoritesAndHistoryAreInBackupsAndOldBackupsStillWork() = runBlocking {
        val r = repo(); val q = r.on(start).first().quotes.single().quote; r.setFavorite(q.id, true)
        assertTrue(r.on(start).first().quotes.single().favorite); assertEquals(listOf(q), r.favorites.first())
        val backup = BackupManager(context, db, SettingsStore(context)); val saved = backup.export()
        r.setFavorite(q.id, false); r.on(start.plusDays(1)).first(); assertTrue(r.favorites.first().isEmpty())
        backup.restore(backup.parse(saved)); assertEquals(listOf(q), r.favorites.first()); assertEquals(1, r.history.first().size)
        val old = saved.replace(Regex(""","quoteDays":\[.*?],"favoriteQuotes":\[.*?]"""), ""); assertFalse("quoteDays" in old)
        backup.restore(backup.parse(old)); assertTrue(r.history.first().isEmpty())
    }
}
