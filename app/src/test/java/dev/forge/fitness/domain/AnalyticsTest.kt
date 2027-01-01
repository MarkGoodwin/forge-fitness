package dev.forge.fitness.domain

import dev.forge.fitness.data.db.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AnalyticsTest {
    private val d = LocalDate.of(2027, 1, 1) // Friday

    @Test fun slotsCoverTheRangeOnceWithoutGaps() {
        for (n in listOf(0L, 6, 13, 14, 29, 89, 200, 800)) {
            val from = d.minusDays(n); val slots = Analytics.slots(from, d)
            assertEquals(from, slots.first().start); assertEquals(d, slots.last().end)
            slots.zipWithNext { a, b -> assertEquals(a.end.plusDays(1), b.start) }
        }
    }
    @Test fun bucketFollowsRangeLength() {
        assertEquals(Bucket.DAY, Analytics.bucket(d.minusDays(6), d)); assertEquals(Bucket.WEEK, Analytics.bucket(d.minusDays(29), d))
        assertEquals(Bucket.WEEK, Analytics.bucket(d.minusDays(89), d)); assertEquals(Bucket.MONTH, Analytics.bucket(d.minusDays(364), d))
    }

    private val a = Activity(id = "a", name = "A", position = 0); private val b = Activity(id = "b", name = "B", position = 1)
    private fun day(date: LocalDate, sa: ItemState, sb: ItemState) = DaySummary(date, listOf(DayItem(a, sa, true, 0.0, null), DayItem(b, sb, true, 0.0, null)))

    @Test fun todayCountsOnlyOnceComplete() {
        val past = day(d.minusDays(1), ItemState.DONE, ItemState.SKIPPED)
        assertEquals(Rate(1, 2), Analytics.completion(listOf(past, day(d, ItemState.DONE, ItemState.OPEN)), d))
        assertEquals(Rate(3, 4), Analytics.completion(listOf(past, day(d, ItemState.DONE, ItemState.DONE)), d))
    }
    @Test fun restDaysDoNotLowerTheRate() {
        assertNull(Analytics.completion(listOf(DaySummary(d.minusDays(1), emptyList())), d).fraction)
    }
    @Test fun activityRates() {
        val r = Analytics.byActivity(listOf(day(d.minusDays(1), ItemState.DONE, ItemState.PARTIAL), day(d, ItemState.DONE, ItemState.OPEN)), d)
        assertEquals(listOf("a" to Rate(2, 2), "b" to Rate(0, 1)), r.map { it.first.id to it.second })
    }
    @Test fun ticksAreRoundAndCoverTheData() {
        for ((lo, hi) in listOf(0.0 to 4.0, 0.0 to 35210.0, 205.0 to 215.0, 180.0 to 180.0, 0.0 to 100.0, 0.0 to 0.0, 0.3 to 0.7)) {
            val t = Analytics.ticks(lo, hi)
            assertTrue("$lo..$hi gives $t", t.first() <= lo + 1e-9 && t.last() >= hi - 1e-9 && t.size in 2..6)
        }
        assertEquals(listOf(0.0, 1.0), Analytics.ticks(0.0, 1.0, whole = true))
        assertEquals(100.0, Analytics.ticks(0.0, 100.0).last(), 1e-9)
    }
}
